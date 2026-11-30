# 引擎生命周期 / 服务消息协议 JVM 集成测试

从仓库根目录运行（Python 3.9+，完整 JDK 11+；无第三方依赖）：

```sh
python3 tests/integration/run.py
python3 tests/integration/run.py --repeat 20
```

`--repeat` 每次启动一个新的 JVM，避免上一轮静态 owner / executor 状态掩盖问题。
`--keep-generated` 可保留生成源文件和 class 文件，默认删除运行器创建的专用临时目录。
运行器使用 `javac --release 11 -encoding UTF-8`，打印本轮生产源 SHA-256 和抽取声明数。
失败的 Java 断言、javac 失败、子进程失败或 60 秒超时均使运行器非零退出。

## 与生产源码的耦合

- 直接编译真实 `RimeDispatcher`、`RimeLifecycleImpl`、`RimeLifecycle`、
  `RimeLifecycleOwner` 和 `SchemaItem`；不另写调度器/生命周期状态机。
- Python 词法扫描屏蔽注释和字符串后匹配括号，逐字截取实际 `Rime` 构造器
  （含匿名 `nativeStartup` / `nativeFinalize`），以及 `startup`、`finalize`、
  `finishStopped`、`withRimeContext`、`restartNative`、`syncUserData`、
  `handleRimeNotification`、静态 `handleRimeMessage`、`publishCurrentStatus`、
  `restoreSchemaIfAvailable`、订阅方法、相关 getter / 字段 / Consumer。
- 生成类仍叫 `Rime`，因此原有 `Rime.this` 无需改写。声明和方法体不做替换。
- 服务的队列 / drain / 提交 / onRimeKey / onText / applySchemaToView 也逐字抽取；
  不手写第二份队列或顺序协议。当前共抽取 Rime 33、服务 19 个声明。
- 替身仅覆盖 native、数据/存储、配置、消息类型/状态处理/Flow、Android Handler/Looper、
  editor/view，以及服务所调用的引擎接口。它们记录调用、控制 latch，不能决定
  READY / closing / owner / admission。状态处理替身刻意不额外补 owner/closing 守卫。

## 42 项动态测试组

1. native startup 完成后才恢复；恢复、状态读取、缓存和 Flow 发布全部先于 READY。
2. STARTING 关闭在 native 被 latch 卡住时仍返回；拒绝后续请求，不恢复、不 READY，
   慢 exit 未完成前保持 STOPPING；重复关闭只实际退出一次，scheduler 被关闭。
3. 快速 A → 已取消 B → C：A 慢 startup/exit 收尾后 C 才进入 native；B 不启动，
   旧实例重复关闭不清掉新 owner。
4. owner 线程和外部线程的 native 通知都只排队、不等待，params 数组在入队前浅克隆。
5. 捕获真实排队 lambda，模拟已出队回调；分别改变 owner token / closing 后直接执行，
   证明执行时守卫生效，而非只依赖 dispatcher 取消。owner token 替换是测试边界注入。
6. nativeCreate 转换卡住旧 A 的 commit/status；关闭 A、注册 B handler 并排队 B startup
   后再放行，B 和共享 Flow 都不收到 A 的旧消息。
7. native startup（含 JNI 风格 checked Exception）、恢复、null/空 status、状态读取异常
   均不 READY 且执行收尾；无存储时未启动实例也可幂等关闭且不能重新激活。
8. 部署/重启撤 READY，首个新状态完成后才恢复；部署中关闭不再发布 READY。
   runtime 及 JNI 风格 checked startup/exit 异常都进入 STOPPED，后继实例仍能启动。
9. 同步 checked 异常模拟 native gate 已关闭，Java 随之收尾并允许后继启动；
   正常 sync false / true 均保留 READY。checked 异常通过 sneaky-throw 注入，
   与 JNI ThrowNew 不受 Java 方法 throws 声明约束的情况对应。
10. 保存方案为空/null、未启用、null 清单、残留清单但缺配置、配置 id 不一致、
    读/关配置异常时不调用 select；有效且清单含 null 项时可恢复，配置按路径关闭。
    fake native select 对未知 id 也返回 true，防止只测布尔返回值掩盖真实陷阱。
11. 服务消息 FIFO / 单次 post 合并 / 原 Runnable identity 清除 / commit 重入 /
    锁外处理 / 后台禁止 drain / closing / 替换 owner；真实 onRimeKey 返回 fallback
    前应用旧 commit；真实 onText 在下一事件读取 editor 及直接提交前应用前段 commit。
12. 首次 default/status 方案能渲染一次，同 id 状态不重建，换 id / force 会刷新，
    closing 不渲染。只验证提取 helper 的行为，不声称验证了 Android 视图构建。

并单独输出 **4 项 STRUCTURAL 检查**：服务恢复不再 post、启动前订阅、
销毁先 closing/清 pending/取消任务并条件清单例、Status 分支先应用 schema、
启动路径不删除 LOCK。这些是静态检查，不计为动态运行覆盖。

## 边界与判读

- 注入失败时，生产代码会向 stderr 打印预期的异常堆栈。判据是最终
  `JVM TESTS 42 passed`、运行器成功信息及 **exit code 0**，不是 stderr 是否为空。
- JDK 对 `finalize()` 给出的 deprecated 提示符合现有生产 API，不表示测试失败。
- CountDownLatch 固定竞态位置，不依赖 sleep 或概率性“压力碰撞”。
- 这是 **纯 JVM 协议集成测试**，不是完整 Rime.java / TrimeService Android 编译，
  不覆盖真实 Handler/Looper 调度、InputConnection、布局、JNI/维护线程、数据库/LOCK、
  schema 配置文件解析、native 多线程互锁、SIGSEGV 或真机输入法切换回归。
- READY 断言验证生产协议调用状态处理边界的顺序；真实状态对象完整性和 Android UI
  显示仍需 Android/JNI/真机回归。该测试不替代 Android Gradle 构建。
