package me.rerere.rikkahub.data.files;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;

/**
 * 清理退役的本地推理目录。
 *
 * <p>{@code filesDir/litert-models} 存旧版导入的权重，文件名与扩展名由原文件决定；
 * {@code cacheDir/litertlm} 存旧运行时的缓存，嵌套结构没有固定形态。这两个目录各自独立清理，
 * 启动时可以反复重试。名字相近的 {@code litert-models-backup}、{@code litertlm-notes.txt}
 * 不是它们的一部分，一个都不碰；设置里记下的 {@code modelPath} 也从不拿来当删除目标。
 *
 * <p>清理是幂等的：目录本来就不在，或者上一轮已经删干净，都算成功——不抛、也不报失败。
 * 两个根各自独立：一个删不掉只占它自己那一项，另一个照清。同名但已经不是目录的条目原样留着，
 * 作为失败记一笔，下次启动再看。
 *
 * <p>遍历用 {@link Files#walkFileTree} 的默认选项，不跟随软链：根目录本身是软链时只摘链接，
 * 链接指向的东西原样留着；目录里的软链同理，悬空的那种也一样能摘掉。
 */
public final class RetiredLocalModelFiles {

    /** 旧版导入的权重目录，在 {@code filesDir} 下。 */
    private static final String MODEL_DIRECTORY = "litert-models";

    /** 旧运行时的缓存目录，在 {@code cacheDir} 下。 */
    private static final String CACHE_DIRECTORY = "litertlm";

    private RetiredLocalModelFiles() {
        // 只有静态方法，没有实例
    }

    /**
     * 删掉两个退役目录，返回没删干净的根。
     *
     * <p>返回空列表表示全部清完（或者本来就不在）。调用方在启动时后台跑一次，失败只记日志，
     * 下次启动再试。
     */
    public static List<Failure> cleanup(Context context) {
        return cleanup(context.getFilesDir(), context.getCacheDir());
    }

    static List<Failure> cleanup(File filesDir, File cacheDir) {
        List<Failure> failures = new ArrayList<>();
        cleanDirectory(filesDir, MODEL_DIRECTORY, failures);
        cleanDirectory(cacheDir, CACHE_DIRECTORY, failures);
        return failures;
    }

    private static void cleanDirectory(File parent, String name, List<Failure> failures) {
        if (parent == null) return;
        File directory = new File(parent, name);
        try {
            Path path = directory.toPath();
            if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) return;
            BasicFileAttributes attributes = Files.readAttributes(
                    path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            // 普通文件或别的条目不是旧模型目录：不删，交给失败日志。
            if (!attributes.isDirectory() && !attributes.isSymbolicLink()) {
                throw new IOException("Not a retired model directory: " + directory);
            }
            Files.walkFileTree(path, DeletingVisitor.INSTANCE);
        } catch (IOException | RuntimeException error) {
            // 删不动：没有写权限、遍历期间被系统回收……这一段跑在启动流程里，不能把 App 带崩
            failures.add(new Failure(directory, error));
        }
    }

    /**
     * 只删不建：遍历到的每个文件、每个目录都删掉，软链删链接本身。
     *
     * <p>无状态，两个根共用一份。
     */
    private static final class DeletingVisitor extends SimpleFileVisitor<Path> {

        private static final DeletingVisitor INSTANCE = new DeletingVisitor();

        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
            Files.deleteIfExists(file);
            return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFileFailed(Path file, IOException error) throws IOException {
            // 目录可能不存在，系统也可能在遍历期间把缓存清掉：两种都当已经删了。
            if (error instanceof NoSuchFileException) {
                return FileVisitResult.CONTINUE;
            }
            throw error;
        }

        @Override
        public FileVisitResult postVisitDirectory(Path directory, IOException error) throws IOException {
            if (error != null && !(error instanceof NoSuchFileException)) {
                throw error;
            }
            Files.deleteIfExists(directory);
            return FileVisitResult.CONTINUE;
        }
    }

    /**
     * 一个没清干净的根目录。
     *
     * <p>故意用普通类而不是 record：Kotlin 那边把 {@code getDirectory()} / {@code getError()}
     * 当 {@code failure.directory} / {@code failure.error} 属性读，record 的 {@code directory()} /
     * {@code error()} 不提供这种形状。
     */
    public static final class Failure {

        private final File directory;

        private final Exception error;

        private Failure(File directory, Exception error) {
            this.directory = directory;
            this.error = error;
        }

        /** 没删干净的那个根目录。 */
        public File getDirectory() {
            return directory;
        }

        /** 删它时抛出来的异常，保留原始类型给日志用。 */
        public Exception getError() {
            return error;
        }

        @Override
        public String toString() {
            return "Failure(directory=" + directory + ", error=" + error + ")";
        }
    }
}
