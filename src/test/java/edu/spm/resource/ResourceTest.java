package edu.spm.resource;

import edu.spm.Fixture;
import edu.spm.controller.resource.ResourceServlet;
import edu.spm.dao.resource.ResourceDao;
import edu.spm.exception.Problem;
import edu.spm.model.Actor;
import edu.spm.model.resource.ResourceDto;
import edu.spm.model.resource.ResourceEntity;
import edu.spm.service.resource.ResourceService;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class ResourceTest {

    private static int passed;
    private static int failed;

    interface Body {
        void run() throws Exception;
    }

    public static void main(String[] args) throws Exception {
        pure();
        if (System.getenv("SPM_DB_URL") != null && System.getenv("SPM_FILES") != null) {
            integration();
        } else {
            System.out.println("跳过集成测试：未设置 SPM_DB_URL 或 SPM_FILES");
        }
        System.out.println("RESULT passed=" + passed + " failed=" + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    // ---------------- 纯逻辑 ----------------

    static void pure() throws Exception {
        test("id 解析：正整数与边界", () -> {
            check(ResourceDto.id("1") == 1L, "1");
            check(ResourceDto.id("42") == 42L, "42");
            check(ResourceDto.id("9007199254740991") == 9007199254740991L, "max safe");
        });
        test("id 解析：非法值400", () -> {
            for (String bad : new String[]{"0", "-1", "+1", " 1", "1 ", "1.0", "abc", "0x1", "", "9007199254740992",
                    "9223372036854775808", "99999999999999999999",
                    "999999999999999999999999"}) {
                expectProblem(400, () -> ResourceDto.id(bad));
            }
            expectProblem(400, () -> ResourceDto.id(null));
        });
        test("分页参数缺省与显式空值", () -> {
            check(ResourceDto.page(null) == 1, "page default");
            check(ResourceDto.size(null) == 10, "size default");
            check(ResourceDto.page("3") == 3, "page 3");
            check(ResourceDto.size("50") == 50, "size 50");
            expectProblem(400, () -> ResourceDto.page(""));
            expectProblem(400, () -> ResourceDto.size(""));
            expectProblem(400, () -> ResourceDto.page("0"));
            expectProblem(400, () -> ResourceDto.page("-1"));
            expectProblem(400, () -> ResourceDto.page("abc"));
            expectProblem(400, () -> ResourceDto.size("0"));
            expectProblem(400, () -> ResourceDto.size("51"));
            expectProblem(400, () -> ResourceDto.size("99999999999999999999"));
        });
        test("文本字段裁剪与长度", () -> {
            check("进度".equals(ResourceDto.title("  进度  ")), "title trim");
            check("进度".equals(ResourceDto.category(" 进度 ")), "category trim");
            expectProblem(400, () -> ResourceDto.title("   "));
            expectProblem(400, () -> ResourceDto.title("x".repeat(101)));
            check(ResourceDto.title("x".repeat(100)).length() == 100, "title 100");
            expectProblem(400, () -> ResourceDto.category("x".repeat(33)));
            check(ResourceDto.optionalCategory(null) == null, "category absent");
            expectProblem(400, () -> ResourceDto.optionalCategory(""));
            check(ResourceDto.keyword(null) == null, "keyword absent");
            expectProblem(400, () -> ResourceDto.keyword(""));
            expectProblem(400, () -> ResourceDto.keyword("   "));
            expectProblem(400, () -> ResourceDto.keyword("k".repeat(51)));
            check(ResourceDto.keyword(" 进度 ").equals("进度"), "keyword trim");
        });
        test("布尔严格 true/false", () -> {
            check(ResourceDto.bool("true"), "true");
            check(!ResourceDto.bool("false"), "false");
            for (String bad : new String[]{"TRUE", "1", "0", "yes", "", " true", "false "}) {
                expectProblem(400, () -> ResourceDto.bool(bad));
            }
        });
        test("Range 解析", () -> {
            long total = 86000;
            check(Arrays.equals(ResourceServlet.parseRange("bytes=0-99", total), new long[]{0, 99}), "0-99");
            check(Arrays.equals(ResourceServlet.parseRange("bytes=0-0", total), new long[]{0, 0}), "0-0");
            check(Arrays.equals(ResourceServlet.parseRange("bytes=100-", total), new long[]{100, 85999}), "open end");
            check(Arrays.equals(ResourceServlet.parseRange("bytes=-100", total), new long[]{85900, 85999}), "suffix");
            check(Arrays.equals(ResourceServlet.parseRange("bytes=-999999", total), new long[]{0, 85999}), "suffix large");
            check(Arrays.equals(ResourceServlet.parseRange("bytes=85999-90000", total), new long[]{85999, 85999}), "clamp end");
            check(ResourceServlet.parseRange("bytes=86000-", total) == null, "start >= total");
            check(ResourceServlet.parseRange("bytes=5-3", total) == null, "end < start");
            check(ResourceServlet.parseRange("bytes=0-1,3-4", total) == null, "multi range");
            check(ResourceServlet.parseRange("bytes=-0", total) == null, "suffix zero");
            check(ResourceServlet.parseRange("bytes=-", total) == null, "empty");
            check(ResourceServlet.parseRange("bytes=abc", total) == null, "alpha");
            check(ResourceServlet.parseRange("items=0-1", total) == null, "unit");
            check(ResourceServlet.parseRange("bytes=99999999999999999999-", total) == null, "overflow");
            check(ResourceServlet.parseRange(null, total) == null, "null");
        });
        test("文件类型：扩展名 + MIME", () -> {
            check("VIDEO".equals(ResourceService.classify("lesson.mp4", "video/mp4").kind()), "mp4");
            check("DOC".equals(ResourceService.classify("a.PDF", "application/pdf").kind()), "pdf");
            check("DOC".equals(ResourceService.classify("a.pptx",
                    "application/vnd.openxmlformats-officedocument.presentationml.presentation").kind()), "pptx");
            check("DOC".equals(ResourceService.classify("a.docx",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document").kind()), "docx");
            check("DOC".equals(ResourceService.classify("a.docx",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document; charset=x").kind()), "param ct");
            expectProblem(415, () -> ResourceService.classify("a.exe", "application/octet-stream"));
            expectProblem(415, () -> ResourceService.classify("a.mp4", "application/pdf"));
            expectProblem(415, () -> ResourceService.classify("a.pdf", "application/octet-stream"));
            expectProblem(415, () -> ResourceService.classify("a.mp4", null));
            expectProblem(415, () -> ResourceService.classify("noext", "video/mp4"));
            expectProblem(415, () -> ResourceService.classify("a.mp4.exe", "video/mp4"));
        });
        test("原文件名：路径字符与长度", () -> {
            check("lesson.mp4".equals(ResourceService.originalName(" lesson.mp4 ")), "trim");
            expectProblem(400, () -> ResourceService.originalName("../x.mp4"));
            expectProblem(400, () -> ResourceService.originalName("a\\b.mp4"));
            expectProblem(400, () -> ResourceService.originalName("a/b.mp4"));
            expectProblem(400, () -> ResourceService.originalName("a:b.mp4"));
            expectProblem(400, () -> ResourceService.originalName("a\u0000.mp4"));
            expectProblem(400, () -> ResourceService.originalName(""));
            expectProblem(400, () -> ResourceService.originalName("."));
            expectProblem(400, () -> ResourceService.originalName(".."));
            expectProblem(400, () -> ResourceService.originalName("a".repeat(147) + ".mp4"));
            expectProblem(400, () -> ResourceService.originalName(null));
            check(ResourceService.originalName("a".repeat(146) + ".mp4").length() == 150, "150 ok");
        });
        test("文件头校验", () -> {
            Path dir = Files.createTempDirectory("spm4-rt-");
            try {
                Path goodMp4 = dir.resolve("good.mp4");
                Files.write(goodMp4, mp4(64, (byte) 1));
                ResourceService.verifyContent(goodMp4, "mp4");

                Path badMp4 = dir.resolve("bad.mp4");
                Files.writeString(badMp4, "this is not a video at all");
                expectProblem(415, () -> ResourceService.verifyContent(badMp4, "mp4"));

                Path shifted = dir.resolve("shifted.mp4");
                Files.write(shifted, "0000xftypisom0000".getBytes(StandardCharsets.ISO_8859_1));
                expectProblem(415, () -> ResourceService.verifyContent(shifted, "mp4"));

                Path goodPdf = dir.resolve("good.pdf");
                Files.writeString(goodPdf, "%PDF-1.7\n1 0 obj\n");
                ResourceService.verifyContent(goodPdf, "pdf");

                Path badPdf = dir.resolve("bad.pdf");
                Files.write(badPdf, mp4(64, (byte) 2));
                expectProblem(415, () -> ResourceService.verifyContent(badPdf, "pdf"));

                Path goodDocx = dir.resolve("good.docx");
                Files.write(goodDocx, ooxml(true));
                ResourceService.verifyContent(goodDocx, "docx");
                expectProblem(415, () -> ResourceService.verifyContent(goodDocx, "pptx"));
                expectProblem(415, () -> ResourceService.verifyContent(goodDocx, "pdf"));
                expectProblem(415, () -> ResourceService.verifyContent(goodDocx, "mp4"));

                Path goodPptx = dir.resolve("good.pptx");
                Files.write(goodPptx, ooxml(false));
                ResourceService.verifyContent(goodPptx, "pptx");
                expectProblem(415, () -> ResourceService.verifyContent(goodPptx, "docx"));

                Path fakeZip = dir.resolve("fake.docx");
                Files.write(fakeZip, new byte[]{'P', 'K', 3, 4, 1, 2, 3, 4, 5, 6, 7, 8});
                expectProblem(415, () -> ResourceService.verifyContent(fakeZip, "docx"));

                Path emptyZip = dir.resolve("empty.docx");
                Files.write(emptyZip, ooxmlOnlyContentTypes());
                expectProblem(415, () -> ResourceService.verifyContent(emptyZip, "docx"));
            } finally {
                try (var s = Files.list(dir)) {
                    for (Path p : s.toList()) {
                        Files.deleteIfExists(p);
                    }
                }
                Files.deleteIfExists(dir);
            }
        });
    }

    // ---------------- 集成（真实 MySQL + SPM_FILES） ----------------

    static void integration() throws Exception {
        ResourceService svc = new ResourceService();
        ResourceDao dao = new ResourceDao();
        Fixture fixture = new Fixture();
        Actor teacher = fixture.active(1);
        Actor alice = fixture.active(2);
        byte[] mp4 = mp4(86000, (byte) 7);

        test("集成: 学生上传403", () -> expectProblem(403,
                () -> svc.upload(alice, new ResourceDto.UploadRequest("t", "c", true), bytes("a.mp4", "video/mp4", mp4))));

        long[] idRef = new long[1];
        test("集成: 教师上传MP4成功", () -> {
            long id = svc.upload(teacher, new ResourceDto.UploadRequest("  进度练习  ", "进度", true),
                    bytes("lesson.mp4", "video/mp4", mp4));
            check(id > 0, "id>0");
            idRef[0] = id;
        });
        long id = idRef[0];

        test("集成: 详情字段与列表", () -> {
            ResourceDto.Item it = svc.item(alice, id);
            check(it.id() == id && "进度练习".equals(it.title()) && "进度".equals(it.category()), "basic");
            check("VIDEO".equals(it.kind()) && "lesson.mp4".equals(it.originalName()) && it.bytes() == 86000, "file fields");
            check(it.downloadable() && it.ownerId() == 1, "flags");
            ResourceDto.ListResult r = svc.list(alice, "进度", "进度", 1, 10);
            check(r.total() >= 1 && r.items().stream().anyMatch(x -> x.id() == id), "filter hit");
            check(svc.list(alice, "不存在的分类zzz", null, 1, 10).total() == 0, "category miss");
            check(svc.list(alice, null, "无此关键字zzz", 1, 10).total() == 0, "keyword miss");
            check(svc.list(alice, null, "%", 1, 10).total() == 0, "like escape %");
            check(svc.list(alice, null, "_", 1, 10).total() == 0, "like escape _");
            check(svc.list(alice, null, null, 999999999, 50).items().isEmpty(), "beyond page empty");
            check(svc.list(alice, null, null, 1, 50).items().size() <= 50, "size cap");
        });
        test("集成: 播放/下载权限", () -> {
            svc.playable(alice, id);
            svc.downloadable(alice, id);
        });
        long[] secondRef = new long[1];
        test("集成: PDF 上传与播放415", () -> {
            byte[] pdf = ("%PDF-1.4\n" + "x".repeat(200)).getBytes(StandardCharsets.ISO_8859_1);
            long doc = svc.upload(teacher, new ResourceDto.UploadRequest("讲义", "资料", true),
                    bytes("notes.pdf", "application/pdf", pdf));
            secondRef[0] = doc;
            ResourceDto.Item it = svc.item(alice, doc);
            check("DOC".equals(it.kind()), "kind DOC");
            expectProblem(415, () -> svc.playable(alice, doc));
            expectProblem(415, () -> svc.playable(teacher, doc));
            svc.downloadable(alice, doc);
        });
        test("集成: 编辑关闭下载后学生403/教师可下", () -> {
            svc.edit(teacher, new ResourceDto.EditRequest(id, "进度练习", "进度", false), null);
            expectProblem(403, () -> svc.downloadable(alice, id));
            svc.downloadable(teacher, id);
            svc.playable(alice, id);
            expectProblem(403, () -> svc.edit(alice, new ResourceDto.EditRequest(id, "x", "y", true), null));
            expectProblem(403, () -> svc.delete(alice, id));
        });
        test("集成: 替换文件，旧文件清理，新文件生效", () -> {
            ResourceEntity before = dao.read(c -> dao.findActive(c, id, ResourceService.COURSE_ID));
            Path oldPath = svc.resolve(before);
            byte[] mp4b = mp4(90000, (byte) 9);
            svc.edit(teacher, new ResourceDto.EditRequest(id, "进度练习二", "进度二", true),
                    bytes("lesson2.mp4", "video/mp4", mp4b));
            ResourceEntity after = dao.read(c -> dao.findActive(c, id, ResourceService.COURSE_ID));
            check(after.bytes() == 90000 && "lesson2.mp4".equals(after.originalName()), "replaced fields");
            check("进度练习二".equals(after.title()) && "进度二".equals(after.category()) && after.downloadable(), "info fields");
            check(!before.storageKey().equals(after.storageKey()), "new storage key");
            check(!Files.exists(oldPath), "old file cleaned");
            check(Files.exists(svc.resolve(after)), "new file exists");
        });
        test("集成: 非法上传无副作用", () -> {
            long total = svc.list(alice, null, null, 1, 10).total();
            expectProblem(415, () -> svc.upload(teacher, new ResourceDto.UploadRequest("伪", "进度", true),
                    bytes("fake.mp4", "video/mp4", "not a video content".getBytes(StandardCharsets.UTF_8))));
            expectProblem(400, () -> svc.upload(teacher, new ResourceDto.UploadRequest("空", "进度", true),
                    bytes("empty.mp4", "video/mp4", new byte[0])));
            expectProblem(413, () -> svc.upload(teacher, new ResourceDto.UploadRequest("大", "进度", true),
                    bytes("big.pdf", "application/pdf", pdfOfSize(ResourceService.MAX_DOC_BYTES + 1))));
            expectProblem(400, () -> svc.upload(teacher, new ResourceDto.UploadRequest("   ", "进度", true),
                    bytes("a.mp4", "video/mp4", mp4)));
            expectProblem(400, () -> svc.upload(teacher, new ResourceDto.UploadRequest("路径", "进度", true),
                    bytes("../evil.mp4", "video/mp4", mp4)));
            expectProblem(415, () -> svc.upload(teacher, new ResourceDto.UploadRequest("扩展名", "进度", true),
                    bytes("run.exe", "application/octet-stream", mp4)));
            expectProblem(404, () -> svc.edit(teacher, new ResourceDto.EditRequest(9007199254740991L, "t", "c", true), null));
            expectProblem(404, () -> svc.delete(teacher, 9007199254740991L));
            check(svc.list(alice, null, null, 1, 10).total() == total, "no side effect");
        });
        test("集成: 编辑失败无副作用", () -> {
            ResourceDto.Item before = svc.item(alice, id);
            expectProblem(415, () -> svc.edit(teacher, new ResourceDto.EditRequest(id, "不应生效", "分类", false),
                    bytes("bad.mp4", "video/mp4", "broken".getBytes(StandardCharsets.UTF_8))));
            expectProblem(403, () -> svc.edit(alice, new ResourceDto.EditRequest(id, "学生改", "分类", false), null));
            ResourceDto.Item after = svc.item(alice, id);
            check(before.equals(after), "unchanged");
        });
        test("集成: 删除后不可见且文件清理", () -> {
            ResourceEntity e = dao.read(c -> dao.findActive(c, id, ResourceService.COURSE_ID));
            Path file = svc.resolve(e);
            svc.delete(teacher, id);
            check(!Files.exists(file), "file removed");
            expectProblem(404, () -> svc.item(alice, id));
            expectProblem(404, () -> svc.playable(alice, id));
            expectProblem(404, () -> svc.downloadable(teacher, id));
            expectProblem(404, () -> svc.delete(teacher, id));
            expectProblem(404, () -> svc.edit(teacher, new ResourceDto.EditRequest(id, "t", "c", true), null));
            check(svc.list(alice, null, null, 1, 50).items().stream().noneMatch(x -> x.id() == id), "hidden from list");
        });
        test("集成: 清理第二份测试资源", () -> {
            svc.delete(teacher, secondRef[0]);
            expectProblem(404, () -> svc.item(alice, secondRef[0]));
        });
    }

    // ---------------- 工具 ----------------

    static void test(String name, Body body) {
        try {
            body.run();
            passed++;
            System.out.println("PASS " + name);
        } catch (Throwable t) {
            failed++;
            System.out.println("FAIL " + name + " -> " + t);
        }
    }

    static void check(boolean ok, String msg) {
        if (!ok) {
            throw new AssertionError(msg);
        }
    }

    static void expectProblem(int status, Body body) {
        try {
            body.run();
        } catch (Problem p) {
            if (p.status == status) {
                return;
            }
            throw new AssertionError("期望 status " + status + "，实际 " + p.status + "（" + p.getMessage() + "）");
        } catch (Exception e) {
            throw new AssertionError("期望 Problem(" + status + ")，实际抛出 " + e, e);
        }
        throw new AssertionError("期望 Problem(" + status + ")，但未抛出异常");
    }

    static byte[] mp4(int size, byte fill) {
        byte[] b = new byte[size];
        Arrays.fill(b, fill);
        b[0] = 0;
        b[1] = 0;
        b[2] = 0;
        b[3] = 0x18;
        b[4] = 'f';
        b[5] = 't';
        b[6] = 'y';
        b[7] = 'p';
        b[8] = 'i';
        b[9] = 's';
        b[10] = 'o';
        b[11] = 'm';
        return b;
    }

    static byte[] pdfOfSize(long size) {
        byte[] b = new byte[(int) size];
        byte[] head = "%PDF-1.7\n".getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(head, 0, b, 0, head.length);
        return b;
    }

    static byte[] ooxml(boolean docx) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bos)) {
            z.putNextEntry(new ZipEntry("[Content_Types].xml"));
            z.write("<Types/>".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            z.putNextEntry(new ZipEntry(docx ? "word/document.xml" : "ppt/presentation.xml"));
            z.write("<doc/>".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        return bos.toByteArray();
    }

    static byte[] ooxmlOnlyContentTypes() throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bos)) {
            z.putNextEntry(new ZipEntry("[Content_Types].xml"));
            z.write("<Types/>".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        return bos.toByteArray();
    }

    static ResourceDto.FileInput bytes(String name, String contentType, byte[] data) {
        return new ResourceDto.FileInput() {
            @Override
            public String originalName() {
                return name;
            }

            @Override
            public String contentType() {
                return contentType;
            }

            @Override
            public long size() {
                return data.length;
            }

            @Override
            public InputStream open() {
                return new ByteArrayInputStream(data);
            }
        };
    }
}
