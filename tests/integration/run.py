#!/usr/bin/env python3
"""Run source-coupled lifecycle protocols without Android or JNI."""
from __future__ import annotations
import argparse
import hashlib
from pathlib import Path
import shutil
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
CORE = ROOT / "app/src/main/java/com/osfans/trime/core"
SERVICE = ROOT / "app/src/main/java/com/osfans/trime/TrimeService.java"
NL = chr(10)

def masked(source: str) -> str:
    """Lexically hide comments/literals without changing source positions."""
    result = list(source)
    i = 0
    while i < len(source):
        start = i
        if source.startswith("//", i):
            end = source.find(NL, i)
            i = len(source) if end < 0 else end
        elif source.startswith("/*", i):
            end = source.find("*/", i + 2)
            assert end >= 0, "Unclosed Java comment"
            i = end + 2
        elif source[i] in (chr(34), chr(39)):
            quote = source[i]
            i += 1
            while i < len(source):
                if source[i] == chr(92):
                    i += 2
                elif source[i] == quote:
                    i += 1
                    break
                else:
                    i += 1
            else:
                raise AssertionError("Unclosed Java literal")
        else:
            i += 1
            continue
        for index in range(start, i):
            if result[index] != NL:
                result[index] = " "
    return "".join(result)

def block(source: str, signature: str) -> str:
    code = masked(source)
    marker = "    " + signature + " {"
    assert code.count(marker) == 1, "Expected one declaration: " + signature
    start = code.index(marker)
    opening = start + len(marker) - 1
    depth = 1
    for end in range(opening + 1, len(code)):
        depth += (code[end] == "{") - (code[end] == "}")
        if depth == 0:
            return source[start:end + 1]
    raise AssertionError("Unclosed declaration: " + signature)

def field(source: str, name: str) -> str:
    candidates = [line for line in source.splitlines()
                  if line.startswith("    private ") and name in line.replace(";", " ").replace("=", " ").split()
                  and line.rstrip().endswith(";")]
    assert len(candidates) == 1, f"Expected one field {name}, got {len(candidates)}"
    return candidates[0]

def extract(source: str, fields: list[str], methods: list[str]) -> tuple[str, int]:
    slices = [field(source, name) for name in fields] + [block(source, method) for method in methods]
    assert all(part in source for part in slices)
    return (NL * 2).join(slices), len(slices)

def structural_checks(rime: str, service: str) -> None:
    create = block(service, "public void onCreate()")
    restore_begin = create.index("mRime = new Rime(new Runnable()")
    restore_end = create.index("Rime.registerRimeMessageHandler", restore_begin)
    restore = masked(create[restore_begin:restore_end])
    assert "Rime.restoreSchemaIfAvailable(savedSchemaId)" in restore
    assert "isActiveService()" in restore and ".post(" not in restore
    assert create.index("savedSchemaId") < restore_begin
    assert create.index("Rime.registerRimeMessageHandler") < create.index("mRime.startup()")
    print("PASS STRUCTURAL service-restore-direct-on-engine-and-subscribe-before-start", flush=True)
    destroy = "".join(masked(block(service, "public void onDestroy()")).split())
    assert destroy.index("mClosing=true") < destroy.index("mPendingRimeMessages.clear()")
    assert destroy.index("mPendingRimeMessages.clear()") < destroy.index("removeCallbacksAndMessages")
    assert destroy.index("mClosing=true") < destroy.index("mRootInputView.dispose()") < destroy.index("mRime.finalize()")
    assert "if(sInstance==this)sInstance=null;" in destroy
    incoming = "".join(masked(block(service, "private void handleRimeMessage(RimeMessage<?> message)")).split())
    assert incoming.split("{", 1)[1].startswith("if(!isActiveService())return;")
    print("PASS STRUCTURAL service-close-clears-pending-before-engine-and-guards-owner", flush=True)
    status_branch = incoming.split("instanceofRimeMessage.StatusMessage", 1)[1]
    assert status_branch.index("applySchemaToView(status.getSchemaId(),false)") < status_branch.index("updateStatus(status)")
    print("PASS STRUCTURAL initial-status-applies-schema-before-status-update", flush=True)
    for fragment in (create, block(rime, "public static void startRime(boolean fullCheck)")):
        assert ".delete(" not in masked(fragment) and "LOCK" not in fragment
    print("PASS STRUCTURAL no-startup-LOCK-file-deletion", flush=True)

def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repeat", type=int, default=1)
    parser.add_argument("--keep-generated", action="store_true")
    args = parser.parse_args()
    assert args.repeat > 0, "--repeat must be positive"
    assert shutil.which("javac") and shutil.which("java"), "A full JDK 11+ is required"
    rime = (CORE / "Rime.java").read_text(encoding="utf-8")
    service = SERVICE.read_text(encoding="utf-8")
    structural_checks(rime, service)
    rime_fields = ["lifecycleImpl", "lifecycleLock", "closing", "activeInstance", "messageFlow_",
                   "appContext", "statusCached", "scheduler", "dispatcher", "mMessageHandler", "rimeMessageHandlers"]
    rime_methods = [
        "public Rime(Runnable runnable)", "public RimeLifecycle getLifecycle()",
        "public RimeLifecycle.State getState()", "public boolean isReady()",
        "public RimeProto.Status getStatusCached()", "private <T> T withRimeContext(Callable<T> block)",
        "public void deploy()", "public void restart()", "private void restartNative(boolean fullCheck) throws Exception",
        "public boolean syncUserData()",
        "public boolean selectSchema(String schemaId)",
        "public static boolean restoreSchemaIfAvailable(String schemaId)",
        "public static void startRime(boolean fullCheck)",
        "public static void handleRimeNotification(int type, Object[] params)",
        "public static void handleRimeMessage(int type, Object[] params)",
        "public void startup()", "public void finalize()", "private void finishStopped()",
        "private static void publishCurrentStatus()", "public interface Consumer<T>",
        "public static void registerRimeMessageHandler(Consumer<RimeMessage<?>> handler)",
        "public static void unregisterRimeMessageHandler(Consumer<RimeMessage<?>> handler)",
    ]
    service_fields = ["TAG", "sInstance", "mClosing", "mHandler", "mPendingRimeMessages",
                      "mRimeMessagesRunnable", "mRimeMessagesPosted", "mDrainingRimeMessages", "lastCommittedText",
                      "mRenderedSchemaId"]
    service_methods = [
        "private boolean isActiveService()",
        "private void applySchemaToView(String schemaId, boolean force)",
        "private void dispatchRimeMessage(RimeMessage<?> message)", "private void drainRimeMessages()",
        "public void commitText(CharSequence text)", "private boolean commitText()",
        "private boolean onRimeKey(int[] event)", "public void onText(CharSequence text)",
        "public static boolean isAsciiPrintable(char ch)",
    ]
    rime_members, rime_count = extract(rime, rime_fields, rime_methods)
    service_members, service_count = extract(service, service_fields, service_methods)
    work = Path(tempfile.mkdtemp(prefix="trime-rime-integration-"))
    try:
        package = work / "src/com/osfans/trime/core"
        package.mkdir(parents=True)
        for filename, extracted in [("Rime.java", rime_members), ("TrimeService.java", service_members)]:
            template = (HERE / (filename + ".in")).read_text(encoding="utf-8")
            assert template.count("// PRODUCTION_MEMBERS") == 1
            (package / filename).write_text(template.replace("// PRODUCTION_MEMBERS", extracted), encoding="utf-8")
        real_sources = ["RimeDispatcher.java", "RimeLifecycleImpl.java", "RimeLifecycle.java",
                        "RimeLifecycleOwner.java", "SchemaItem.java"]
        for name in real_sources:
            shutil.copyfile(CORE / name, package / name)
        for name in ["RimeBoundary.java", "RimeLifecycleIntegrationTest.java"]:
            shutil.copyfile(HERE / name, package / name)
        for path in [CORE / "Rime.java", SERVICE] + [CORE / name for name in real_sources]:
            digest = hashlib.sha256(path.read_bytes()).hexdigest()
            print(f"SOURCE {path.relative_to(ROOT)} sha256={digest}", flush=True)
        print(f"EXTRACTED Rime={rime_count}; TrimeService={service_count}; declarations preserved verbatim", flush=True)
        classes = work / "classes"
        classes.mkdir()
        subprocess.run(["javac", "--release", "11", "-encoding", "UTF-8", "-d", str(classes)]
                       + [str(path) for path in sorted(package.glob("*.java"))], check=True)
        for iteration in range(args.repeat):
            print(f"JVM RUN {iteration + 1}/{args.repeat}", flush=True)
            subprocess.run(["java", "-ea", "-cp", str(classes),
                            "com.osfans.trime.core.RimeLifecycleIntegrationTest"], check=True, timeout=60)
        print(f"RESULT {args.repeat} JVM suite(s) passed; plus 4 STRUCTURAL checks", flush=True)
        print("BOUNDARY no Android Looper/layout, JNI, database, or device crash regression is executed", flush=True)
    finally:
        if args.keep_generated:
            print(f"GENERATED {work}", flush=True)
        else:
            resolved_work = work.resolve()
            assert resolved_work.parent == Path(tempfile.gettempdir()).resolve(), "Unexpected cleanup parent"
            assert resolved_work.name.startswith("trime-rime-integration-"), "Unexpected cleanup target"
            shutil.rmtree(resolved_work)

if __name__ == "__main__":
    main()
