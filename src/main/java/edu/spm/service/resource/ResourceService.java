package edu.spm.service.resource;

import edu.spm.common.Auth;
import edu.spm.dao.resource.ResourceDao;
import edu.spm.exception.Problem;
import edu.spm.model.Actor;
import edu.spm.model.resource.ResourceDto;
import edu.spm.model.resource.ResourceEntity;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public final class ResourceService {

    public static final long COURSE_ID = 1L;
    public static final long MAX_VIDEO_BYTES = 100L * 1024 * 1024;
    public static final long MAX_DOC_BYTES = 20L * 1024 * 1024;
    public static final long MAX_REQUEST_BYTES = 101L * 1024 * 1024;

    private static final Logger LOG = Logger.getLogger("edu.spm.resource");

    private static final Map<String, String> MIME = Map.of(
            "mp4", "video/mp4",
            "pdf", "application/pdf",
            "pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document");

    private static final Map<String, String> KIND = Map.of(
            "mp4", "VIDEO",
            "pdf", "DOC",
            "pptx", "DOC",
            "docx", "DOC");

    private static final Queue<Path> PENDING_CLEANUP = new ConcurrentLinkedQueue<>();

    private final ResourceDao dao = new ResourceDao();

    public record FileType(String name, String ext, String kind) {
    }

    private record Stored(String key, Path path, long bytes) {
    }

    // ---------- 写操作 ----------

    public long upload(Actor actor, ResourceDto.UploadRequest req, ResourceDto.FileInput file)
            throws SQLException, IOException {
        Auth.teacher(actor);
        retryPending();
        String title = ResourceDto.title(req.title());
        String category = ResourceDto.category(req.category());
        if (file == null) {
            throw new Problem(400, "参数错误");
        }
        FileType type = classify(file.originalName(), file.contentType());
        Stored stored = store(file, type);
        ResourceEntity entity = new ResourceEntity(0, null, COURSE_ID, actor.id(), title, category,
                type.kind(), stored.key(), type.name(), stored.bytes(), req.downloadable(), "ACTIVE");
        try {
            return dao.inTransaction(c -> dao.insert(c, entity));
        } catch (SQLException | RuntimeException e) {
            discard(stored.path());
            throw e;
        }
    }

    public void edit(Actor actor, ResourceDto.EditRequest req, ResourceDto.FileInput file)
            throws SQLException, IOException {
        Auth.teacher(actor);
        retryPending();
        String title = ResourceDto.title(req.title());
        String category = ResourceDto.category(req.category());
        ResourceEntity old = dao.read(c -> dao.findActive(c, req.id(), COURSE_ID));
        if (old == null) {
            throw new Problem(404, "资源不存在");
        }
        Stored stored = null;
        FileType type = null;
        if (file != null) {
            type = classify(file.originalName(), file.contentType());
            stored = store(file, type);
        }
        final Stored nw = stored;
        final FileType nt = type;
        ResourceEntity updated = new ResourceEntity(
                old.id(), old.createdAt(), old.courseId(), old.ownerId(), title, category,
                nw == null ? old.kind() : nt.kind(),
                nw == null ? old.storageKey() : nw.key(),
                nw == null ? old.originalName() : nt.name(),
                nw == null ? old.bytes() : nw.bytes(),
                req.downloadable(), "ACTIVE");
        try {
            dao.inTransaction(c -> {
                int n = nw == null ? dao.updateInfo(c, updated) : dao.replaceFile(c, updated);
                if (n != 1) {
                    throw new Problem(404, "资源不存在");
                }
                return null;
            });
        } catch (SQLException | RuntimeException e) {
            if (nw != null) {
                discard(nw.path());
            }
            throw e;
        }
        if (nw != null) {
            cleanup(pathOf(old.storageKey()));
        }
    }

    public void delete(Actor actor, long id) throws SQLException {
        Auth.teacher(actor);
        retryPending();
        ResourceEntity old = dao.read(c -> dao.findActive(c, id, COURSE_ID));
        if (old == null) {
            throw new Problem(404, "资源不存在");
        }
        dao.inTransaction(c -> {
            int n = dao.markDeleted(c, id, COURSE_ID);
            if (n != 1) {
                throw new Problem(404, "资源不存在");
            }
            return null;
        });
        cleanup(pathOf(old.storageKey()));
    }

    // ---------- 读操作 ----------

    public ResourceDto.ListResult list(Actor actor, String category, String keyword, int page, int size)
            throws SQLException {
        requireLogin(actor);
        return dao.read(c -> {
            long total = dao.count(c, COURSE_ID, category, keyword);
            long offset = (long) (page - 1) * size;
            List<ResourceDto.Item> items = new ArrayList<>();
            if (offset < total) {
                for (ResourceEntity e : dao.search(c, COURSE_ID, category, keyword, size, (int) offset)) {
                    items.add(toItem(e));
                }
            }
            return new ResourceDto.ListResult(items, page, size, total);
        });
    }

    public ResourceDto.Item item(Actor actor, long id) throws SQLException {
        return toItem(load(actor, id));
    }

    public ResourceEntity playable(Actor actor, long id) throws SQLException {
        ResourceEntity e = load(actor, id);
        if (!"VIDEO".equals(e.kind())) {
            throw new Problem(415, "仅支持视频播放");
        }
        return e;
    }

    public ResourceEntity downloadable(Actor actor, long id) throws SQLException {
        ResourceEntity e = load(actor, id);
        if (!"TEACHER".equals(actor.role()) && !e.downloadable()) {
            throw new Problem(403, "无权下载");
        }
        return e;
    }

    private ResourceEntity load(Actor actor, long id) throws SQLException {
        requireLogin(actor);
        ResourceEntity e = dao.read(c -> dao.findActive(c, id, COURSE_ID));
        if (e == null) {
            throw new Problem(404, "资源不存在");
        }
        return e;
    }

    private static void requireLogin(Actor actor) {
        if (actor == null) {
            throw new Problem(401, "请登录");
        }
    }

    static ResourceDto.Item toItem(ResourceEntity e) {
        return new ResourceDto.Item(e.id(), e.title(), e.category(), e.kind(), e.originalName(),
                e.bytes(), e.downloadable(), e.ownerId());
    }

    // ---------- 文件类型与内容校验 ----------

    public static String originalName(String raw) {
        if (raw == null) {
            throw new Problem(400, "参数错误");
        }
        String name = raw.strip();
        if (name.isEmpty() || name.length() > 150 || name.equals(".") || name.equals("..")) {
            throw new Problem(400, "参数错误");
        }
        for (int i = 0; i < name.length(); i++) {
            char ch = name.charAt(i);
            if (ch < 0x20 || ch == 0x7F || ch == '/' || ch == '\\' || ch == ':' || ch == '*'
                    || ch == '?' || ch == '"' || ch == '<' || ch == '>' || ch == '|') {
                throw new Problem(400, "参数错误");
            }
        }
        return name;
    }

    public static FileType classify(String originalName, String contentType) {
        String name = originalName(originalName);
        String ext = extension(name);
        String expect = MIME.get(ext);
        if (expect == null) {
            throw new Problem(415, "媒体类型不支持");
        }
        String ct = contentType == null ? "" : contentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        if (!expect.equals(ct)) {
            throw new Problem(415, "媒体类型不支持");
        }
        return new FileType(name, ext, KIND.get(ext));
    }

    public static String extension(String name) {
        int i = name.lastIndexOf('.');
        return i < 0 ? "" : name.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    public static String mimeOf(ResourceEntity e) {
        if ("VIDEO".equals(e.kind())) {
            return "video/mp4";
        }
        return MIME.getOrDefault(extension(e.originalName()), "application/octet-stream");
    }

    public static void verifyContent(Path file, String ext) throws IOException {
        byte[] head = new byte[16];
        int n;
        try (InputStream in = Files.newInputStream(file)) {
            n = in.readNBytes(head, 0, head.length);
        }
        switch (ext) {
            case "mp4" -> {
                if (n < 12 || head[4] != 'f' || head[5] != 't' || head[6] != 'y' || head[7] != 'p') {
                    throw new Problem(415, "文件内容与类型不符");
                }
            }
            case "pdf" -> {
                if (n < 5 || head[0] != '%' || head[1] != 'P' || head[2] != 'D' || head[3] != 'F' || head[4] != '-') {
                    throw new Problem(415, "文件内容与类型不符");
                }
            }
            case "pptx" -> requireOoxml(head, n, file, "ppt/presentation.xml");
            case "docx" -> requireOoxml(head, n, file, "word/document.xml");
            default -> throw new Problem(415, "媒体类型不支持");
        }
    }

    private static void requireOoxml(byte[] head, int n, Path file, String mainPart) {
        boolean zip = n >= 4 && head[0] == 'P' && head[1] == 'K'
                && (head[2] == 3 && head[3] == 4 || head[2] == 5 && head[3] == 6 || head[2] == 7 && head[3] == 8);
        if (!zip) {
            throw new Problem(415, "文件内容与类型不符");
        }
        boolean contentTypes = false;
        boolean main = false;
        try (ZipFile z = new ZipFile(file.toFile(), StandardCharsets.UTF_8)) {
            Enumeration<? extends ZipEntry> entries = z.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if ("[Content_Types].xml".equals(name)) {
                    contentTypes = true;
                } else if (mainPart.equals(name)) {
                    main = true;
                }
            }
        } catch (IOException e) {
            throw new Problem(415, "文件内容与类型不符");
        }
        if (!contentTypes || !main) {
            throw new Problem(415, "文件内容与类型不符");
        }
    }

    // ---------- 文件落盘与清理 ----------

    private Stored store(ResourceDto.FileInput file, FileType type) throws IOException {
        long limit = "VIDEO".equals(type.kind()) ? MAX_VIDEO_BYTES : MAX_DOC_BYTES;
        if (file.size() > limit) {
            throw new Problem(413, "文件过大");
        }
        if (file.size() == 0) {
            throw new Problem(400, "文件为空");
        }
        Path dir = storageDir();
        Path temp = dir.resolve(".tmp-" + UUID.randomUUID());
        long count = 0;
        try {
            try (InputStream in = file.open();
                 OutputStream out = Files.newOutputStream(temp, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    count += n;
                    if (count > limit) {
                        throw new Problem(413, "文件过大");
                    }
                    out.write(buf, 0, n);
                }
            }
            if (count == 0) {
                throw new Problem(400, "文件为空");
            }
            verifyContent(temp, type.ext());
        } catch (IOException | RuntimeException e) {
            discard(temp);
            throw e;
        }
        String key = UUID.randomUUID().toString();
        Path target = dir.resolve(key);
        try {
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target);
            }
        } catch (IOException e) {
            discard(temp);
            throw e;
        }
        return new Stored(key, target, count);
    }

    public Path resolve(ResourceEntity e) {
        Path p = pathOf(e.storageKey());
        if (!Files.isRegularFile(p)) {
            LOG.warning("资源文件缺失 id=" + e.id());
            throw new Problem(500, "服务异常");
        }
        return p;
    }

    private static Path pathOf(String storageKey) {
        if (storageKey == null || !storageKey.matches("[0-9a-fA-F-]{36}")) {
            throw new Problem(500, "服务异常");
        }
        Path dir = storageDir();
        Path p = dir.resolve(storageKey).normalize();
        if (!p.startsWith(dir)) {
            throw new Problem(500, "服务异常");
        }
        return p;
    }

    private static Path storageDir() {
        String dir = System.getenv("SPM_FILES");
        if (dir == null || dir.isBlank()) {
            throw new Problem(500, "服务异常");
        }
        try {
            return Files.createDirectories(Paths.get(dir).toAbsolutePath().normalize());
        } catch (IOException e) {
            throw new Problem(500, "服务异常");
        }
    }

    private void cleanup(Path p) {
        try {
            Files.deleteIfExists(p);
        } catch (IOException e) {
            PENDING_CLEANUP.add(p);
            LOG.warning("清理文件失败，已记录重试: " + p.getFileName() + " " + e);
        }
    }

    private void discard(Path p) {
        try {
            Files.deleteIfExists(p);
        } catch (IOException e) {
            PENDING_CLEANUP.add(p);
            LOG.warning("丢弃文件失败，已记录重试: " + p.getFileName() + " " + e);
        }
    }

    private void retryPending() {
        int n = PENDING_CLEANUP.size();
        for (int i = 0; i < n; i++) {
            Path p = PENDING_CLEANUP.poll();
            if (p == null) {
                break;
            }
            try {
                Files.deleteIfExists(p);
                LOG.info("待删文件重试清理成功: " + p.getFileName());
            } catch (IOException e) {
                PENDING_CLEANUP.add(p);
                LOG.warning("待删文件重试清理失败: " + p.getFileName() + " " + e);
            }
        }
    }
}
