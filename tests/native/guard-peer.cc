#include "engine-guard.h"

// Check that inline singleton storage really is shared across translation units.
bool guardRunningFromPeer() {
  EngineGuard::Lock lock;
  return lock.running();
}
