// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <cassert>
#include <functional>
#include <memory>
#include <mutex>
#include <utility>
#include <vector>

// One boundary for all JNI access to librime, including direct UI/Lua calls.
// Notification callbacks must NOT acquire it: finalize/startup can join a
// maintenance thread which is emitting a notification. Java only enqueues those
// notifications, without waiting for the engine queue to process them.
class EngineGuard {
 public:
  enum class State { Stopped, Starting, Running, Syncing, Closing };

  class Lock {
   public:
    Lock() : engine_(instance()), lock_(engine_.mutex_) { ++engine_.depth_; }
    ~Lock() { --engine_.depth_; }
    Lock(const Lock&) = delete;
    Lock& operator=(const Lock&) = delete;

    bool running() const { return engine_.state_ == State::Running; }

    // Recursive ordinary calls are allowed, but a callback must never tear down
    // or restart the engine underneath an active native operation.
    bool beginStartup() { return begin(State::Stopped, State::Starting); }
    bool beginSync() { return begin(State::Running, State::Syncing); }
    bool beginClose() { return begin(State::Running, State::Closing); }
    void finishRunning() {
      drainDeferred();
      engine_.state_ = State::Running;
    }
    void finishStopped() {
      engine_.state_ = State::Stopped;
      drainDeferred();
    }

    // Closing a Config may auto-save its data. During a maintenance transition,
    // defer that release rather than race maintenance or block a UI close call.
    void closeConfigWhenStable(const void* config, std::function<void()> cleanup) {
      if (engine_.state_ == State::Running || engine_.state_ == State::Stopped) {
        cleanup();
      } else {
        for (const auto& pending : engine_.deferredConfigCloses_) {
          if (pending.first == config) return;
        }
        engine_.deferredConfigCloses_.emplace_back(config, std::move(cleanup));
      }
    }

    void drainDeferred() {
      decltype(engine_.deferredConfigCloses_) pending;
      pending.swap(engine_.deferredConfigCloses_);
      for (auto& cleanup : pending) cleanup.second();
    }

    // A maintenance join can be long. Keep the non-Running gate published,
    // but let UI getters acquire the mutex and return their unavailable value.
    // No lifecycle may start while this wait is in progress.
    template <typename Wait>
    void waitUnlocked(Wait wait) {
      assert(engine_.depth_ == 1 && !running());
      --engine_.depth_;
      lock_.unlock();
      try {
        wait();
      } catch (...) {
        lock_.lock();
        ++engine_.depth_;
        throw;
      }
      lock_.lock();
      ++engine_.depth_;
    }

   private:
    bool begin(State expected, State next) {
      if (engine_.depth_ != 1 || engine_.state_ != expected) return false;
      engine_.state_ = next;
      return true;
    }

    EngineGuard& engine_;
    std::unique_lock<std::recursive_mutex> lock_;
  };

 private:
  static EngineGuard& instance() {
    static EngineGuard engine;
    return engine;
  }

  std::recursive_mutex mutex_;
  State state_ = State::Stopped;
  unsigned depth_ = 0;  // Only read/written while holding mutex_.
  std::vector<std::pair<const void*, std::function<void()>>> deferredConfigCloses_;
};

// The factory/constructor may call Java/Lua before a holder has been published.
// Recursive getters must not construct a second session in that interval. All
// accesses (including reset/destruction) require an EngineGuard::Lock.
template <typename Holder>
class GuardedSession {
 public:
  Holder* get(const EngineGuard::Lock& operation) {
    if (!operation.running() || creating_) return nullptr;
    if (!holder_) {
      struct Creating {
        explicit Creating(bool& flag) : flag_(flag) { flag_ = true; }
        ~Creating() { flag_ = false; }
        bool& flag_;
      } creating(creating_);
      try {
        holder_ = std::make_unique<Holder>();
      } catch (...) {
        return nullptr;
      }
    }
    return holder_.get();
  }

  void reset(const EngineGuard::Lock&) { holder_.reset(); }

 private:
  std::unique_ptr<Holder> holder_;
  bool creating_ = false;
};
