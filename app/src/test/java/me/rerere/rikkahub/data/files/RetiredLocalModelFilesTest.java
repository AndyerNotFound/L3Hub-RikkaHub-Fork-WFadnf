/*
 * Keep this file's fixture names together: a renamed directory or a new neighbour should make the
 * "keeps sibling files" case fail instead of silently widening the cleanup.
 */
package me.rerere.rikkahub.data.files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.util.List;

/**
 * 退役本地推理目录的清理：删的是这两个专用目录本身，不是别的模型文件。
 *
 * <p>目录里的东西没有固定形态——模型文件名跟用户选的文件走，进程被杀时会留下
 * {@code .importing-*.tmp}，运行时缓存是嵌套的，还可能混着软链。这里逐条盯着
 * “该删的删干净、不该动的原样留着”。
 */
public class RetiredLocalModelFilesTest {

    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();

    private File filesRoot() {
        return new File(temporary.getRoot(), "files");
    }

    private File cacheRoot() {
        return new File(temporary.getRoot(), "cache");
    }

    private File modelDirectory() {
        return new File(filesRoot(), "litert-models");
    }

    private File cacheDirectory() {
        return new File(cacheRoot(), "litertlm");
    }

    private static File write(File file, String contents) throws IOException {
        File parent = file.getParentFile();
        if (parent != null) {
            assertTrue("建不出父目录: " + parent, parent.isDirectory() || parent.mkdirs());
        }
        Files.write(file.toPath(), contents.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static boolean link(File target, File link) {
        File parent = link.getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        try {
            Files.createSymbolicLink(link.toPath(), target.toPath());
            return true;
        } catch (IOException | UnsupportedOperationException | SecurityException error) {
            // FAT / exFAT 之类的文件系统不支持软链，调用方据此跳过
            return false;
        }
    }

    private static boolean existsNoFollow(File file) {
        return Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS);
    }

    private List<RetiredLocalModelFiles.Failure> cleanup() {
        return RetiredLocalModelFiles.cleanup(filesRoot(), cacheRoot());
    }
    @Test
    public void deletesModelDirectoryWithArbitraryNamesAndLeftovers() throws IOException {
        write(new File(modelDirectory(), "qwen3-0.6b.litertlm"), "weights");
        // 导入时文件名跟着用户选的文件走，空格、括号、中文都会出现
        write(new File(modelDirectory(), "我的 模型 (2).litertlm"), "weights");
        write(new File(modelDirectory(), "weights-without-extension"), "weights");
        // 进程被杀留下的半截临时文件，和写了一半的正式文件
        write(new File(modelDirectory(), ".importing-1234567890.tmp"), "half");
        write(new File(modelDirectory(), "truncated.litertlm"), "tru");

        List<RetiredLocalModelFiles.Failure> failures = cleanup();

        assertTrue("不应有删除失败: " + failures, failures.isEmpty());
        assertFalse(modelDirectory().exists());
    }

    @Test
    public void deletesNestedRuntimeCache() throws IOException {
        write(new File(cacheDirectory(), "engine.cache"), "cache");
        write(new File(cacheDirectory(), "qwen3-0.6b/backend/gpu/kernel.bin"), "kernel");
        write(new File(cacheDirectory(), "qwen3-0.6b/backend/cpu/deep/leaf.bin"), "leaf");

        List<RetiredLocalModelFiles.Failure> failures = cleanup();

        assertTrue("不应有删除失败: " + failures, failures.isEmpty());
        assertFalse(cacheDirectory().exists());
    }

    @Test
    public void keepsSiblingFilesAndExternallyLocatedFiles() throws IOException {
        write(new File(modelDirectory(), "stale.litertlm"), "stale");
        write(new File(cacheDirectory(), "stale/engine.cache"), "stale");
        // 名字相近但不是这两个专门目录，一个都不该碰
        File siblingModel = write(new File(filesRoot(), "litert-models-backup/keep.litertlm"), "keep");
        File upload = write(new File(filesRoot(), "upload/photo.jpg"), "photo");
        File otherCache = write(new File(cacheRoot(), "litertlm-notes.txt"), "notes");
        File externalFile = write(new File(temporary.getRoot(), "external/weights.litertlm"), "external");

        List<RetiredLocalModelFiles.Failure> failures = cleanup();

        assertTrue("不应有删除失败: " + failures, failures.isEmpty());
        assertFalse(modelDirectory().exists());
        assertFalse(cacheDirectory().exists());
        assertEquals("keep", read(siblingModel));
        assertEquals("photo", read(upload));
        assertEquals("notes", read(otherCache));
        assertEquals("external", read(externalFile));
    }

    @Test
    public void missingDirectoriesAreNormalAndReRunsAreSafe() throws IOException {
        // 全新安装：两个目录都不存在，什么也不做
        assertTrue(cleanup().isEmpty());

        write(new File(modelDirectory(), "model.litertlm"), "weights");
        write(new File(cacheDirectory(), "nested/engine.cache"), "cache");
        assertTrue(cleanup().isEmpty());
        assertFalse(modelDirectory().exists());
        assertFalse(cacheDirectory().exists());

        // 再来一轮：路径已经不在，仍然当成功，不抛也不报失败
        assertTrue(cleanup().isEmpty());
    }

    @Test
    public void unlinksRootSymbolicLinkWithoutTouchingItsTarget() throws IOException {
        File elsewhere = new File(temporary.getRoot(), "elsewhere");
        File outsideWeight = write(new File(elsewhere, "weights.litertlm"), "outside");
        Assume.assumeTrue("需要软链支持", link(elsewhere, modelDirectory()));

        List<RetiredLocalModelFiles.Failure> failures = cleanup();

        assertTrue("不应有删除失败: " + failures, failures.isEmpty());
        assertFalse("软链本身该被摘掉", existsNoFollow(modelDirectory()));
        assertTrue(existsNoFollow(elsewhere));
        assertEquals("outside", read(outsideWeight));
    }

    @Test
    public void keepsANonDirectoryAtTheRetiredPath() throws IOException {
        File placeholder = write(filesRoot(), "litert-models");
        write(new File(cacheDirectory(), "engine.cache"), "cache");

        List<RetiredLocalModelFiles.Failure> failures = cleanup();

        // 同名普通文件不是旧模型目录：一个字节都不动，记一笔失败，也不妨碍另一个根
        assertEquals("litert-models", read(placeholder));
        assertFalse(cacheDirectory().exists());
        assertEquals("只该报这一条: " + failures, 1, failures.size());
        assertEquals(modelDirectory(), failures.get(0).getDirectory());
    }

    @Test
    public void unlinksNestedSymbolicLinkWithoutTouchingItsTarget() throws IOException {
        write(new File(cacheDirectory(), "engine.cache"), "cache");
        File externalDirectory = new File(temporary.getRoot(), "external-cache");
        File externalFile = write(new File(externalDirectory, "gpu/kernel.bin"), "kernel");
        Assume.assumeTrue("需要软链支持", link(externalDirectory, new File(cacheDirectory(), "shared")));
        Assume.assumeTrue("需要软链支持", link(externalFile, new File(cacheDirectory(), "kernel.link")));
        Assume.assumeTrue(
            "需要软链支持",
            link(new File(temporary.getRoot(), "missing"), new File(cacheDirectory(), "dangling.link"))
        );

        List<RetiredLocalModelFiles.Failure> failures = cleanup();

        assertTrue("不应有删除失败: " + failures, failures.isEmpty());
        assertFalse(cacheDirectory().exists());
        assertTrue(existsNoFollow(externalFile));
        assertEquals("kernel", read(externalFile));
    }

    /**
     * 一个根出错只占它自己那一项，另一个照清——启动时两个目录是两条独立的路。
     *
     * <p>触发失败用的是普通文件：{@code filesDir} 那个位置上放的是普通文件而不是目录，
     * 所以它该作为一条 Failure 报上来。少数平台会把 {@code 普通文件/litert-models} 报成
     * “不存在”，那种情况下按目录不存在处理也算合理，测试跳过而不是硬判失败。
     */
    @Test
    public void oneRootFailingDoesNotHideTheOther() throws IOException {
        File placeholder = write(filesRoot(), "这不是目录");
        write(new File(cacheDirectory(), "qwen3-0.6b/engine.cache"), "cache");

        List<RetiredLocalModelFiles.Failure> failures = cleanup();

        // 这两条不依赖平台差异：出事的根一个字节都没动，另一个根照清不误
        assertEquals("这不是目录", read(placeholder));
        assertFalse(cacheDirectory().exists());

        Assume.assumeTrue(
            "这个平台把 <普通文件>/litert-models 报成了 NoSuchFileException，按目录不存在处理，跳过",
            failures.size() == 1
        );
        RetiredLocalModelFiles.Failure failure = failures.get(0);
        assertEquals(modelDirectory(), failure.getDirectory());
        assertTrue("失败原因是 IOException: " + failure.getError(), failure.getError() instanceof IOException);
        assertFalse(
            "非 NoSuchFileException 才该报上来: " + failure.getError(),
            failure.getError() instanceof NoSuchFileException
        );
    }
}
