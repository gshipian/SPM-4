package edu.spm.controller.resource;

import edu.spm.common.Api;
import edu.spm.common.Auth;
import edu.spm.exception.Problem;
import edu.spm.model.Actor;
import edu.spm.model.resource.ResourceDto;
import edu.spm.model.resource.ResourceEntity;
import edu.spm.service.resource.ResourceService;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.Part;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.SQLException;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@WebServlet("/api/v1/resource/*")
@MultipartConfig(
        fileSizeThreshold = 1024 * 1024,
        maxFileSize = ResourceService.MAX_REQUEST_BYTES,
        maxRequestSize = ResourceService.MAX_REQUEST_BYTES)
public class ResourceServlet extends HttpServlet {

    private final transient ResourceService service = new ResourceService();

    @Override
    protected void service(HttpServletRequest q, HttpServletResponse r) throws IOException, ServletException {
        try {
            dispatch(q, r);
        } catch (SQLException e) {
            throw new ServletException(e);
        }
    }

    private void dispatch(HttpServletRequest q, HttpServletResponse r) throws IOException, ServletException, SQLException {
        String path = q.getPathInfo();
        String method = q.getMethod();
        switch (path == null ? "" : path) {
            case "/upload" -> {
                allow(method, "POST");
                upload(q, r);
            }
            case "/edit" -> {
                allow(method, "PUT");
                edit(q, r);
            }
            case "/item" -> {
                if ("GET".equals(method)) {
                    item(q, r);
                } else if ("DELETE".equals(method)) {
                    delete(q, r);
                } else {
                    throw new Problem(405, "动词不符");
                }
            }
            case "/list" -> {
                allow(method, "GET");
                list(q, r);
            }
            case "/play" -> {
                allow(method, "GET");
                play(q, r);
            }
            case "/download" -> {
                allow(method, "GET");
                download(q, r);
            }
            default -> throw new Problem(404, "接口不存在");
        }
    }

    private static void allow(String method, String expected) {
        if (!expected.equals(method)) {
            throw new Problem(405, "动词不符");
        }
    }

    // ---------- 各接口 ----------

    private void upload(HttpServletRequest q, HttpServletResponse r) throws IOException, ServletException, SQLException {
        Actor actor = Auth.actor(q);
        Auth.teacher(actor);
        Form form = readForm(q, Set.of("title", "category", "downloadable"), true);
        ResourceDto.UploadRequest req = new ResourceDto.UploadRequest(
                ResourceDto.title(form.fields().get("title")),
                ResourceDto.category(form.fields().get("category")),
                ResourceDto.bool(form.fields().get("downloadable")));
        long id = service.upload(actor, req, input(form.file()));
        Api.send(r, 200, "成功", new ResourceDto.IdResult(id));
    }

    private void edit(HttpServletRequest q, HttpServletResponse r) throws IOException, ServletException, SQLException {
        Actor actor = Auth.actor(q);
        Auth.teacher(actor);
        Form form = readForm(q, Set.of("id", "title", "category", "downloadable"), false);
        ResourceDto.EditRequest req = new ResourceDto.EditRequest(
                ResourceDto.id(form.fields().get("id")),
                ResourceDto.title(form.fields().get("title")),
                ResourceDto.category(form.fields().get("category")),
                ResourceDto.bool(form.fields().get("downloadable")));
        service.edit(actor, req, form.file() == null ? null : input(form.file()));
        Api.send(r, 200, "成功", new ResourceDto.OkResult(true));
    }

    private void delete(HttpServletRequest q, HttpServletResponse r) throws IOException, SQLException {
        Actor actor = Auth.actor(q);
        Map<String, String> p = query(q, "id");
        long id = ResourceDto.id(p.get("id"));
        service.delete(actor, id);
        Api.send(r, 200, "成功", new ResourceDto.OkResult(true));
    }

    private void list(HttpServletRequest q, HttpServletResponse r) throws IOException, SQLException {
        Actor actor = Auth.actor(q);
        Map<String, String> p = query(q, "category", "keyword", "page", "size");
        ResourceDto.ListResult result = service.list(actor,
                ResourceDto.optionalCategory(p.get("category")),
                ResourceDto.keyword(p.get("keyword")),
                ResourceDto.page(p.get("page")),
                ResourceDto.size(p.get("size")));
        Api.send(r, 200, "成功", result);
    }

    private void item(HttpServletRequest q, HttpServletResponse r) throws IOException, SQLException {
        Actor actor = Auth.actor(q);
        Map<String, String> p = query(q, "id");
        long id = ResourceDto.id(p.get("id"));
        Api.send(r, 200, "成功", service.item(actor, id));
    }

    private void play(HttpServletRequest q, HttpServletResponse r) throws IOException, SQLException {
        Actor actor = Auth.actor(q);
        Map<String, String> p = query(q, "id");
        long id = ResourceDto.id(p.get("id"));
        ResourceEntity e = service.playable(actor, id);
        Path path = service.resolve(e);
        long total = Files.size(path);
        if (total <= 0) {
            throw new Problem(500, "服务异常");
        }
        r.setContentType(ResourceService.mimeOf(e));
        r.setHeader("Accept-Ranges", "bytes");
        r.setHeader("Content-Disposition", disposition("inline", e.originalName()));
        String range = q.getHeader("Range");
        if (range == null) {
            r.setStatus(200);
            r.setContentLengthLong(total);
            stream(path, 0, total - 1, r);
            return;
        }
        long[] span = parseRange(range, total);
        if (span == null) {
            r.setHeader("Content-Range", "bytes */" + total);
            throw new Problem(416, "区间错误");
        }
        r.setStatus(206);
        r.setHeader("Content-Range", "bytes " + span[0] + "-" + span[1] + "/" + total);
        r.setContentLengthLong(span[1] - span[0] + 1);
        stream(path, span[0], span[1], r);
    }

    private void download(HttpServletRequest q, HttpServletResponse r) throws IOException, SQLException {
        Actor actor = Auth.actor(q);
        Map<String, String> p = query(q, "id");
        long id = ResourceDto.id(p.get("id"));
        ResourceEntity e = service.downloadable(actor, id);
        Path path = service.resolve(e);
        long total = Files.size(path);
        r.setContentType(ResourceService.mimeOf(e));
        r.setHeader("Accept-Ranges", "bytes");
        r.setHeader("Content-Disposition", disposition("attachment", e.originalName()));
        r.setStatus(200);
        r.setContentLengthLong(total);
        if (total > 0) {
            stream(path, 0, total - 1, r);
        }
    }

    // ---------- 请求解析 ----------

    private record Form(Map<String, String> fields, Part file) {
    }

    private static Map<String, String> query(HttpServletRequest q, String... allowed) {
        Set<String> ok = Set.of(allowed);
        Map<String, String> out = new HashMap<>();
        for (Map.Entry<String, String[]> e : q.getParameterMap().entrySet()) {
            if (!ok.contains(e.getKey()) || e.getValue().length != 1) {
                throw new Problem(400, "参数错误");
            }
            out.put(e.getKey(), e.getValue()[0]);
        }
        return out;
    }

    private static Form readForm(HttpServletRequest q, Set<String> required, boolean fileRequired)
            throws IOException, ServletException {
        String ct = q.getContentType();
        if (ct == null || !ct.toLowerCase(Locale.ROOT).startsWith("multipart/form-data")) {
            throw new Problem(400, "参数错误");
        }
        if (q.getQueryString() != null) {
            throw new Problem(400, "参数错误");
        }
        Collection<Part> parts;
        try {
            parts = q.getParts();
        } catch (IllegalStateException e) {
            throw new Problem(413, "文件过大");
        } catch (IOException e) {
            throw new Problem(400, "参数错误");
        } catch (ServletException e) {
            throw new Problem(400, "参数错误");
        }
        Set<String> allowed = new HashSet<>(required);
        allowed.add("file");
        Map<String, String> fields = new HashMap<>();
        Part file = null;
        for (Part p : parts) {
            String name = p.getName();
            String filename = p.getSubmittedFileName();
            if (filename != null) {
                if (!"file".equals(name) || file != null) {
                    throw new Problem(400, "参数错误");
                }
                file = p;
            } else {
                if (name == null || !allowed.contains(name) || fields.containsKey(name)) {
                    throw new Problem(400, "参数错误");
                }
                fields.put(name, readText(p));
            }
        }
        if (file != null && (file.getSubmittedFileName() == null || file.getSubmittedFileName().isEmpty())) {
            if (file.getSize() > 0) {
                throw new Problem(400, "参数错误");
            }
            file = null;
        }
        for (String key : required) {
            if (!fields.containsKey(key)) {
                throw new Problem(400, "参数错误");
            }
        }
        if (fileRequired && file == null) {
            throw new Problem(400, "参数错误");
        }
        return new Form(fields, file);
    }

    private static String readText(Part p) throws IOException {
        try (InputStream in = p.getInputStream()) {
            byte[] b = in.readNBytes(8193);
            if (b.length > 8192) {
                throw new Problem(400, "参数错误");
            }
            return new String(b, StandardCharsets.UTF_8);
        }
    }

    private static ResourceDto.FileInput input(Part p) {
        return new ResourceDto.FileInput() {
            @Override
            public String originalName() {
                return p.getSubmittedFileName();
            }

            @Override
            public String contentType() {
                return p.getContentType();
            }

            @Override
            public long size() {
                return p.getSize();
            }

            @Override
            public InputStream open() throws IOException {
                return p.getInputStream();
            }
        };
    }

    // ---------- 响应辅助 ----------

    public static long[] parseRange(String header, long total) {
        if (header == null || !header.startsWith("bytes=")) {
            return null;
        }
        String spec = header.substring(6);
        if (spec.isEmpty() || spec.indexOf(',') >= 0) {
            return null;
        }
        int dash = spec.indexOf('-');
        if (dash < 0 || spec.indexOf('-', dash + 1) >= 0) {
            return null;
        }
        String a = spec.substring(0, dash);
        String b = spec.substring(dash + 1);
        if (a.isEmpty() && b.isEmpty()) {
            return null;
        }
        if (!a.isEmpty() && !digits(a) || !b.isEmpty() && !digits(b)) {
            return null;
        }
        try {
            if (a.isEmpty()) {
                long suffix = Long.parseLong(b);
                if (suffix <= 0) {
                    return null;
                }
                long start = suffix >= total ? 0 : total - suffix;
                return new long[]{start, total - 1};
            }
            long start = Long.parseLong(a);
            if (start >= total) {
                return null;
            }
            long end = b.isEmpty() ? total - 1 : Long.parseLong(b);
            if (end < start) {
                return null;
            }
            if (end >= total) {
                end = total - 1;
            }
            return new long[]{start, end};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean digits(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    static String disposition(String type, String name) {
        StringBuilder ascii = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            ascii.append(c >= 0x20 && c <= 0x7E && c != '"' && c != '\\' ? c : '_');
        }
        String encoded = URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20");
        return type + "; filename=\"" + ascii + "\"; filename*=UTF-8''" + encoded;
    }

    private static void stream(Path path, long start, long end, HttpServletResponse r) throws IOException {
        try (FileChannel ch = FileChannel.open(path, StandardOpenOption.READ)) {
            ch.position(start);
            OutputStream out = r.getOutputStream();
            ByteBuffer buf = ByteBuffer.allocate(64 * 1024);
            long remaining = end - start + 1;
            while (remaining > 0) {
                buf.clear();
                buf.limit((int) Math.min(buf.capacity(), remaining));
                int n = ch.read(buf);
                if (n < 0) {
                    break;
                }
                out.write(buf.array(), 0, n);
                remaining -= n;
            }
            out.flush();
        }
    }
}
