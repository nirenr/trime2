/* SPDX-License-Identifier: GPL-3.0-or-later */
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.SourcePositions;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.ToolProvider;

/** Tests the actual lifecycle/queue methods without an Android runtime or JNI. */
public final class RootInputViewLifecycleTest {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        Path sourcePath = args.length == 0
                ? Path.of("app/src/main/java/com/osfans/trime/RootInputView.java")
                : Path.of(args[0]);
        Path fixturePath = Path.of("tests/ui/RootInputViewLifecycleHarness.java.in");
        String source = Files.readString(sourcePath, StandardCharsets.UTF_8);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        check(compiler != null, "A full JDK is required");
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        Set<String> fields = new HashSet<>(List.of(
                "mHandler", "mLifecycleLock", "mOwner", "mDisposed",
                "mCloud", "mLastCloudText", "mCloudRunnable",
                "mPreedit", "mLastComposingText", "mComposingRunnable",
                "mStartIdx", "mHasComposition", "mCompositionMinLength",
                "mUpdateCandidateRunnable", "mFilterCandidateRunnable",
                "mShowExtractedCandidatesView", "mExpandedCandidateView",
                "mCandidateView", "mRoot", "mCenterLayout", "mInputView",
                "mCustomView", "mClipboardKeyboardView"));
        Set<String> methods = new HashSet<>(List.of(
                "<init>", "isActive", "dispose", "postIfActive", "postLatestIfActive",
                "setTheme", "setStyle", "updateCandidate", "filterCandidate",
                "setComposingText", "setCloudText", "setKeyboard", "setSchema",
                "setCandidates", "setSmallMode", "setFloatMode", "setComposition",
                "addCompositions", "showToolbarView"));
        Set<String> guarded = new HashSet<>(List.of(
                "initView", "setTheme", "setStyle", "invalidateComposingKeys",
                "showCustomView", "showExtractedCandidatesView", "showSymbolsView",
                "setShifted", "invalidateAllKeys", "showClipboardView",
                "showToolbarView", "setAsciiMode", "onUpdateCursorAnchorInfo",
                "updateWindow"));
        StringBuilder members = new StringBuilder();
        try (var files = compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
            var inputs = files.getJavaFileObjects(sourcePath.toFile());
            JavacTask parser = (JavacTask) compiler.getTask(null, files, diagnostics,
                    List.of("-proc:none"), null, inputs);
            CompilationUnitTree unit = parser.parse().iterator().next();
            SourcePositions positions = Trees.instance(parser).getSourcePositions();
            ClassTree root = null;
            for (Tree declaration : unit.getTypeDecls()) {
                if (declaration instanceof ClassTree
                        && ((ClassTree) declaration).getSimpleName().contentEquals("RootInputView")) {
                    root = (ClassTree) declaration;
                }
            }
            check(root != null, "RootInputView class not found");
            for (Tree member : root.getMembers()) {
                boolean selected = false;
                if (member instanceof VariableTree) {
                    selected = fields.remove(((VariableTree) member).getName().toString());
                } else if (member instanceof MethodTree) {
                    MethodTree method = (MethodTree) member;
                    String name = method.getName().toString();
                    selected = methods.remove(name);
                    if (guarded.remove(name)) {
                        check(method.getBody().getStatements().get(0).toString()
                                .contains("!isActive()"), name + " must guard before side effects");
                    }
                    if (List.of("dispose", "postIfActive", "postLatestIfActive").contains(name)) {
                        check(method.getBody().getStatements().get(0).toString()
                                .startsWith("synchronized (mLifecycleLock)"), name + " must share the lock");
                    }
                }
                if (selected) {
                    int start = (int) positions.getStartPosition(unit, member);
                    int end = (int) positions.getEndPosition(unit, member);
                    members.append(source, start, end).append(System.lineSeparator());
                }
            }
            new TreeScanner<Void, Void>() {
                @Override public Void visitMethod(MethodTree method, Void unused) {
                    String name = method.getName().toString();
                    if (List.of("onClick", "onLongClick", "onTouch", "onApplyWindowInsets").contains(name)) {
                        check(method.getBody().getStatements().get(0).toString()
                                .contains("!isActive()"), name + " must reject stale callbacks");
                    }
                    if (name.equals("onSizeChanged")) {
                        check(method.getBody().getStatements().get(1).toString()
                                .contains("!isActive()"), "size callback must reject stale views");
                    }
                    return super.visitMethod(method, unused);
                }
            }.scan(root, null);
        }
        check(diagnostics.getDiagnostics().stream().noneMatch(d -> d.getKind() == Diagnostic.Kind.ERROR),
                "Production source must parse: " + diagnostics.getDiagnostics());
        check(fields.isEmpty() && methods.isEmpty() && guarded.isEmpty(),
                "Missing members: " + fields + methods + guarded);
        check(!source.contains("isAttachedToWindow("), "Unattached initialization must stay valid");
        check(!source.contains("TrimeService.getInstance().getMaxWidth()"),
                "Width reads must use the fixed owner");
        String fixture = Files.readString(fixturePath, StandardCharsets.UTF_8);
        String generated = fixture.replace("// PRODUCTION_MEMBERS", members.toString());
        Path work = Files.createTempDirectory("trime-ui-lifecycle-");
        Path harness = work.resolve("RootInputView.java");
        Files.writeString(harness, generated, StandardCharsets.UTF_8);
        try (var files = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            boolean compiled = compiler.getTask(null, files, null,
                    List.of("--release", "11", "-d", work.toString()), null,
                    files.getJavaFileObjects(harness.toFile())).call();
            check(compiled, "Extracted production methods must compile");
        }
        try (URLClassLoader loader = new URLClassLoader(new java.net.URL[] {work.toUri().toURL()})) {
            var run = loader.loadClass("RootInputView").getDeclaredMethod("runTests");
            run.setAccessible(true);
            try {
                run.invoke(null);
            } catch (java.lang.reflect.InvocationTargetException failure) {
                throw new AssertionError("Lifecycle regression", failure.getCause());
            }
        }
        System.out.println("PASS source guards, callback guards and Java 11 lifecycle compilation");
        System.out.println("NOTE boundary-only JVM test; Android layout, Looper and JNI still need device validation.");
    }
}
