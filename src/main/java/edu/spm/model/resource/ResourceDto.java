package edu.spm.model.resource;

import edu.spm.exception.Problem;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

public final class ResourceDto {

    private ResourceDto() {
    }

    public interface FileInput {
        String originalName();

        String contentType();

        long size();

        InputStream open() throws IOException;
    }

    public record UploadRequest(String title, String category, boolean downloadable) {
    }

    public record EditRequest(long id, String title, String category, boolean downloadable) {
    }

    public record IdResult(long id) {
    }

    public record OkResult(boolean ok) {
    }

    public record Item(long id, String title, String category, String kind, String originalName,
                       long bytes, boolean downloadable, long ownerId) {
    }

    public record ListResult(List<Item> items, int page, int size, long total) {
    }

    public static String title(String raw) {
        String v = text(raw);
        if (v.isEmpty() || v.length() > 100) {
            throw bad();
        }
        return v;
    }

    public static String category(String raw) {
        String v = text(raw);
        if (v.isEmpty() || v.length() > 32) {
            throw bad();
        }
        return v;
    }

    public static String optionalCategory(String raw) {
        return raw == null ? null : category(raw);
    }

    public static String keyword(String raw) {
        if (raw == null) {
            return null;
        }
        String v = text(raw);
        if (v.isEmpty() || v.length() > 50) {
            throw bad();
        }
        return v;
    }

    public static boolean bool(String raw) {
        if ("true".equals(raw)) {
            return true;
        }
        if ("false".equals(raw)) {
            return false;
        }
        throw bad();
    }

    public static final long MAX_SAFE_INTEGER = 9007199254740991L;

    public static long id(String raw) {
        if (raw == null || !raw.matches("[0-9]+")) {
            throw bad();
        }
        long v;
        try {
            v = Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw bad();
        }
        if (v < 1 || v > MAX_SAFE_INTEGER) {
            throw bad();
        }
        return v;
    }

    public static int page(String raw) {
        if (raw == null) {
            return 1;
        }
        return positiveInt(raw);
    }

    public static int size(String raw) {
        if (raw == null) {
            return 10;
        }
        int v = positiveInt(raw);
        if (v > 50) {
            throw bad();
        }
        return v;
    }

    private static int positiveInt(String raw) {
        if (raw == null || !raw.matches("[0-9]+")) {
            throw bad();
        }
        int v;
        try {
            v = Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw bad();
        }
        if (v < 1) {
            throw bad();
        }
        return v;
    }

    private static String text(String raw) {
        if (raw == null) {
            throw bad();
        }
        return raw.strip();
    }

    private static Problem bad() {
        return new Problem(400, "参数错误");
    }
}
