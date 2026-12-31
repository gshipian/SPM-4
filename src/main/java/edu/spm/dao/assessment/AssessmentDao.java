package edu.spm.dao.assessment;

import edu.spm.common.Db;
import edu.spm.model.assessment.AssessmentEntity.*;
import edu.spm.model.assessment.AssessmentDto.Stats;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.*;

public final class AssessmentDao {
    private final Connection db;
    private AssessmentDao(Connection db) { this.db = db; }

    public interface Task<T> { T run(AssessmentDao dao) throws SQLException; }

    public static <T> T transaction(Task<T> task) throws SQLException {
        try (Connection db = Db.open()) {
            db.setAutoCommit(false);
            try {
                T result = task.run(new AssessmentDao(db));
                db.commit();
                return result;
            } catch (SQLException | RuntimeException ex) {
                try { db.rollback(); } catch (SQLException failure) { ex.addSuppressed(failure); }
                throw ex;
            }
        }
    }

    private interface Reader<T> { T read(ResultSet rows) throws SQLException; }

    private void bind(PreparedStatement p, Object... args) throws SQLException {
        for (int i = 0; i < args.length; i++) p.setObject(i + 1, args[i]);
    }

    private <T> List<T> query(String sql, Reader<T> reader, Object... args) throws SQLException {
        try (var p = db.prepareStatement(sql)) {
            bind(p, args);
            try (var rows = p.executeQuery()) {
                List<T> result = new ArrayList<>();
                while (rows.next()) result.add(reader.read(rows));
                return result;
            }
        }
    }

    private <T> T one(String sql, Reader<T> reader, Object... args) throws SQLException {
        var rows = query(sql, reader, args);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private int update(String sql, Object... args) throws SQLException {
        try (var p = db.prepareStatement(sql)) {
            bind(p, args);
            return p.executeUpdate();
        }
    }

    private long insert(String sql, Object... args) throws SQLException {
        try (var p = db.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bind(p, args);
            p.executeUpdate();
            try (var keys = p.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Missing generated key");
                return keys.getLong(1);
            }
        }
    }

    public boolean teaches(long id) throws SQLException {
        return one("SELECT id FROM courses WHERE id=1 AND teacherId=?", r -> r.getLong(1), id) != null;
    }

    private Activity activityRow(ResultSet r) throws SQLException {
        return new Activity(r.getLong("id"), r.getLong("teacherId"), r.getString("kind"),
            r.getString("title"), r.getString("description"), r.getObject("dueAt", LocalDateTime.class),
            r.getString("state"));
    }

    private static final String COURSE = " FROM activities WHERE courseId=1 AND (? IS NULL OR kind=?)";
    public long count(String kind) throws SQLException {
        return one("SELECT COUNT(*)" + COURSE, r -> r.getLong(1), kind, kind);
    }

    public List<Activity> list(String kind, int size, long offset) throws SQLException {
        return query("SELECT *" + COURSE + " ORDER BY id DESC LIMIT ? OFFSET ?",
            this::activityRow, kind, kind, size, offset);
    }

    public Activity activity(long id, boolean lock) throws SQLException {
        return one("SELECT * FROM activities WHERE courseId=1 AND id=?" + (lock ? " FOR UPDATE" : ""),
            this::activityRow, id);
    }

    public long publish(long teacher, String kind, String title, String description, LocalDateTime due)
            throws SQLException {
        return insert("INSERT INTO activities(courseId,teacherId,kind,title,description,dueAt,state) "
            + "VALUES(1,?,?,?,?,?,'OPEN')", teacher, kind, title, description, due);
    }

    public void edit(long id, long teacher, String title, String description, LocalDateTime due)
            throws SQLException {
        update("UPDATE activities SET title=?,description=?,dueAt=? WHERE id=? AND courseId=1 AND teacherId=?",
            title, description, due, id, teacher);
        update("DELETE FROM questions WHERE activityId=?", id);
    }

    public void addQuestion(long id, String prompt, String options, int key) throws SQLException {
        update("INSERT INTO questions(activityId,prompt,optionsJson,correctIndex) VALUES(?,?,?,?)",
            id, prompt, options, key);
    }

    public List<QuestionRow> questions(long id) throws SQLException {
        return query("SELECT * FROM questions WHERE activityId=? ORDER BY id",
            r -> new QuestionRow(r.getLong("id"), r.getString("prompt"), r.getString("optionsJson"),
                r.getInt("correctIndex")), id);
    }

    private SubmissionRow submissionRow(ResultSet r) throws SQLException {
        return new SubmissionRow(r.getLong("id"), r.getLong("studentId"), r.getLong("activityId"),
            r.getString("content"), r.getString("answersJson"), r.getObject("score", Integer.class),
            r.getString("feedback"), r.getObject("submittedAt", LocalDateTime.class));
    }

    public SubmissionRow mine(long id, long student, boolean lock) throws SQLException {
        return one("SELECT * FROM submissions WHERE activityId=? AND studentId=?" + (lock ? " FOR UPDATE" : ""),
            this::submissionRow, id, student);
    }

    public boolean hasWork(long id) throws SQLException {
        return one("SELECT id FROM submissions WHERE activityId=? LIMIT 1 FOR UPDATE",
            r -> r.getLong(1), id) != null;
    }

    public long submit(long id, long student, String content, String answers, Integer score) throws SQLException {
        return insert("INSERT INTO submissions(activityId,studentId,content,answersJson,score,submittedAt) "
            + "VALUES(?,?,?,?,?,UTC_TIMESTAMP())", id, student, content, answers, score);
    }

    public void revise(long id, long student, String content) throws SQLException {
        update("UPDATE submissions SET content=?,submittedAt=UTC_TIMESTAMP() "
            + "WHERE activityId=? AND studentId=? AND score IS NULL", content, id, student);
    }

    public Long activityOf(long submission) throws SQLException {
        return one("SELECT activityId FROM submissions WHERE id=?", r -> r.getLong(1), submission);
    }

    public void grade(long id, long activity, int score, String feedback) throws SQLException {
        update("UPDATE submissions SET score=?,feedback=? WHERE id=? AND activityId=?",
            score, feedback, id, activity);
    }

    public List<SubmissionRow> submissions(long id, int size, long offset) throws SQLException {
        return query("SELECT * FROM submissions WHERE activityId=? ORDER BY id DESC LIMIT ? OFFSET ?",
            this::submissionRow, id, size, offset);
    }

    public Stats stats(long id) throws SQLException {
        return one("SELECT COUNT(*),COUNT(score),ROUND(AVG(score),2) FROM submissions WHERE activityId=?",
            r -> new Stats(r.getLong(1), r.getLong(2), r.getBigDecimal(3)), id);
    }
}
