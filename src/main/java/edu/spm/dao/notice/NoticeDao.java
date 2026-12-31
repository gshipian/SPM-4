package edu.spm.dao.notice;

import edu.spm.common.Db;
import edu.spm.model.notice.NoticeEntity;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;

public final class NoticeDao {

    private NoticeEntity read(ResultSet rs)
            throws SQLException {
        return new NoticeEntity(
            rs.getLong("id"),
            rs.getObject("createdAt", java.time.LocalDateTime.class),
            rs.getLong("courseId"),
            rs.getLong("authorId"),
            rs.getString("title"),
            rs.getString("body"),
            rs.getBoolean("pinned"),
            rs.getString("state")
        );
    }

    public NoticeEntity find(long id)
            throws SQLException {

        String sql = """
            SELECT * FROM notices
            WHERE id = ? AND courseId = 1
            AND state = 'ACTIVE'
            """;

        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement(sql)) {

            ps.setLong(1, id);

            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? read(rs) : null;
            }
        }
    }

    public boolean isCourseTeacher(long actorId)
            throws SQLException {

        String sql = """
            SELECT id FROM courses
            WHERE id = 1 AND teacherId = ?
            """;

        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement(sql)) {

            ps.setLong(1, actorId);

            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }
    public List<NoticeEntity> list(
            String keyword, int page, int size)
            throws SQLException {

        String sql = """
            SELECT * FROM notices
            WHERE courseId = 1 AND state = 'ACTIVE'
            AND (title LIKE ? ESCAPE '!' OR body LIKE ? ESCAPE '!')
            ORDER BY pinned DESC, id DESC
            LIMIT ? OFFSET ?
            """;

        List<NoticeEntity> items = new ArrayList<>();
        String pattern = "%" + keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";

        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement(sql)) {

            ps.setString(1, pattern);
            ps.setString(2, pattern);
            ps.setInt(3, size);
            ps.setLong(4, (long)(page - 1) * size);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(read(rs));
                }
            }
        }

        return items;
    }

    public long count(String keyword)
            throws SQLException {

        String sql = """
            SELECT COUNT(*) FROM notices
            WHERE courseId = 1 AND state = 'ACTIVE'
            AND (title LIKE ? ESCAPE '!' OR body LIKE ? ESCAPE '!')
            """;

        String pattern = "%" + keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";

        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement(sql)) {

            ps.setString(1, pattern);
            ps.setString(2, pattern);

            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }
    public long create(long authorId, String title,
                       String body, boolean pinned)
            throws SQLException {

        String sql = """
            INSERT INTO notices
            (courseId, authorId, title, body, pinned, state, createdAt)
            VALUES (1, ?, ?, ?, ?, 'ACTIVE', UTC_TIMESTAMP())
            """;

        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement(
                 sql, Statement.RETURN_GENERATED_KEYS)) {

            ps.setLong(1, authorId);
            ps.setString(2, title);
            ps.setString(3, body);
            ps.setBoolean(4, pinned);
            ps.executeUpdate();

            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) {
                    return rs.getLong(1);
                }
                throw new SQLException("No generated ID");
            }
        }
    }

    public boolean update(long id, long authorId,
                          String title, String body,
                          boolean pinned)
            throws SQLException {

        String sql = """
            UPDATE notices
            SET title = ?, body = ?, pinned = ?
            WHERE id = ? AND courseId = 1
            AND authorId = ? AND state = 'ACTIVE'
            """;

        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement(sql)) {

            ps.setString(1, title);
            ps.setString(2, body);
            ps.setBoolean(3, pinned);
            ps.setLong(4, id);
            ps.setLong(5, authorId);

            return ps.executeUpdate() > 0;
        }
    }

    public boolean delete(long id, long authorId)
            throws SQLException {

        String sql = """
            UPDATE notices SET state = 'DELETED'
            WHERE id = ? AND courseId = 1
            AND authorId = ? AND state = 'ACTIVE'
            """;

        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement(sql)) {

            ps.setLong(1, id);
            ps.setLong(2, authorId);

            return ps.executeUpdate() > 0;
        }
    }
}