package edu.spm.dao.resource;

import edu.spm.common.Db;
import edu.spm.model.resource.ResourceEntity;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

public final class ResourceDao {

    public interface Sql<T> {
        T apply(Connection c) throws SQLException;
    }

    private static final String COLS =
            "id,createdAt,courseId,ownerId,title,category,kind,storageKey,originalName,bytes,downloadable,state";

    public <T> T read(Sql<T> body) throws SQLException {
        try (Connection c = Db.open()) {
            return body.apply(c);
        }
    }

    public <T> T inTransaction(Sql<T> body) throws SQLException {
        try (Connection c = Db.open()) {
            c.setAutoCommit(false);
            try {
                T value = body.apply(c);
                c.commit();
                return value;
            } catch (SQLException | RuntimeException e) {
                try {
                    c.rollback();
                } catch (SQLException ignored) {
                    // 回滚失败不覆盖原始异常
                }
                throw e;
            }
        }
    }

    public long insert(Connection c, ResourceEntity e) throws SQLException {
        String sql = "INSERT INTO resources(courseId,ownerId,title,category,kind,storageKey,originalName,bytes,downloadable,state)"
                + " VALUES (?,?,?,?,?,?,?,?,?,'ACTIVE')";
        try (PreparedStatement p = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            p.setLong(1, e.courseId());
            p.setLong(2, e.ownerId());
            p.setString(3, e.title());
            p.setString(4, e.category());
            p.setString(5, e.kind());
            p.setString(6, e.storageKey());
            p.setString(7, e.originalName());
            p.setLong(8, e.bytes());
            p.setBoolean(9, e.downloadable());
            p.executeUpdate();
            try (ResultSet r = p.getGeneratedKeys()) {
                if (!r.next()) {
                    throw new SQLException("未返回自增主键");
                }
                return r.getLong(1);
            }
        }
    }

    public ResourceEntity findActive(Connection c, long id, long courseId) throws SQLException {
        String sql = "SELECT " + COLS + " FROM resources WHERE id=? AND courseId=? AND state='ACTIVE'";
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setLong(1, id);
            p.setLong(2, courseId);
            try (ResultSet r = p.executeQuery()) {
                return r.next() ? map(r) : null;
            }
        }
    }

    public int updateInfo(Connection c, ResourceEntity e) throws SQLException {
        String sql = "UPDATE resources SET title=?,category=?,downloadable=?"
                + " WHERE id=? AND courseId=? AND ownerId=? AND state='ACTIVE'";
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setString(1, e.title());
            p.setString(2, e.category());
            p.setBoolean(3, e.downloadable());
            p.setLong(4, e.id());
            p.setLong(5, e.courseId());
            p.setLong(6, e.ownerId());
            return p.executeUpdate();
        }
    }

    public int replaceFile(Connection c, ResourceEntity e) throws SQLException {
        String sql = "UPDATE resources SET title=?,category=?,downloadable=?,kind=?,storageKey=?,originalName=?,bytes=?"
                + " WHERE id=? AND courseId=? AND ownerId=? AND state='ACTIVE'";
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setString(1, e.title());
            p.setString(2, e.category());
            p.setBoolean(3, e.downloadable());
            p.setString(4, e.kind());
            p.setString(5, e.storageKey());
            p.setString(6, e.originalName());
            p.setLong(7, e.bytes());
            p.setLong(8, e.id());
            p.setLong(9, e.courseId());
            p.setLong(10, e.ownerId());
            return p.executeUpdate();
        }
    }

    public int markDeleted(Connection c, long id, long courseId) throws SQLException {
        String sql = "UPDATE resources SET state='DELETED' WHERE id=? AND courseId=? AND state='ACTIVE'";
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setLong(1, id);
            p.setLong(2, courseId);
            return p.executeUpdate();
        }
    }

    public long count(Connection c, long courseId, String category, String keyword) throws SQLException {
        List<Object> args = new ArrayList<>();
        String where = where(courseId, category, keyword, args);
        try (PreparedStatement p = c.prepareStatement("SELECT COUNT(*) FROM resources " + where)) {
            bind(p, args);
            try (ResultSet r = p.executeQuery()) {
                r.next();
                return r.getLong(1);
            }
        }
    }

    public List<ResourceEntity> search(Connection c, long courseId, String category, String keyword,
                                       int limit, int offset) throws SQLException {
        List<Object> args = new ArrayList<>();
        String where = where(courseId, category, keyword, args);
        String sql = "SELECT " + COLS + " FROM resources " + where + " ORDER BY id DESC LIMIT ? OFFSET ?";
        try (PreparedStatement p = c.prepareStatement(sql)) {
            bind(p, args);
            p.setInt(args.size() + 1, limit);
            p.setInt(args.size() + 2, offset);
            List<ResourceEntity> rows = new ArrayList<>();
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    rows.add(map(r));
                }
            }
            return rows;
        }
    }

    private static String where(long courseId, String category, String keyword, List<Object> args) {
        StringBuilder sb = new StringBuilder("WHERE courseId=? AND state='ACTIVE'");
        args.add(courseId);
        if (category != null) {
            sb.append(" AND category=?");
            args.add(category);
        }
        if (keyword != null) {
            sb.append(" AND title LIKE ? ESCAPE '\\\\'");
            args.add("%" + escapeLike(keyword) + "%");
        }
        return sb.toString();
    }

    private static String escapeLike(String keyword) {
        return keyword.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static void bind(PreparedStatement p, List<Object> args) throws SQLException {
        for (int i = 0; i < args.size(); i++) {
            Object v = args.get(i);
            if (v instanceof Long l) {
                p.setLong(i + 1, l);
            } else {
                p.setString(i + 1, (String) v);
            }
        }
    }

    private static ResourceEntity map(ResultSet r) throws SQLException {
        Timestamp ts = r.getTimestamp("createdAt");
        String created = ts == null ? null : ts.toInstant().truncatedTo(ChronoUnit.SECONDS).toString();
        return new ResourceEntity(
                r.getLong("id"),
                created,
                r.getLong("courseId"),
                r.getLong("ownerId"),
                r.getString("title"),
                r.getString("category"),
                r.getString("kind"),
                r.getString("storageKey"),
                r.getString("originalName"),
                r.getLong("bytes"),
                r.getBoolean("downloadable"),
                r.getString("state"));
    }
}
