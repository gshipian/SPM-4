package edu.spm.dao.account;

import edu.spm.model.account.AccountEntity;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/** accounts 表访问层：只做 JDBC，事务边界由 Service 掌握。课程表只读，不在本类维护。 */
public final class AccountDao {

    private static final String COLUMNS = "id,username,displayName,passwordHash,role,state";

    /** 注册写入，角色与状态由 SQL 常量固定，避免调用方注入。 */
    public long insert(Connection c, String username, String displayName, String passwordHash) throws SQLException {
        String sql = "INSERT INTO accounts (username,displayName,passwordHash,role,state)"
                + " VALUES (?,?,?,'STUDENT','ACTIVE')";
        try (PreparedStatement p = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            p.setString(1, username);
            p.setString(2, displayName);
            p.setString(3, passwordHash);
            p.executeUpdate();
            try (ResultSet keys = p.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("未取得新增账号主键");
                }
                return keys.getLong(1);
            }
        }
    }

    public boolean existsUsername(Connection c, String username) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("SELECT 1 FROM accounts WHERE username=?")) {
            p.setString(1, username);
            try (ResultSet r = p.executeQuery()) {
                return r.next();
            }
        }
    }

    public AccountEntity byUsername(Connection c, String username) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("SELECT " + COLUMNS + " FROM accounts WHERE username=?")) {
            p.setString(1, username);
            try (ResultSet r = p.executeQuery()) {
                return r.next() ? row(r) : null;
            }
        }
    }

    public AccountEntity byId(Connection c, long id) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("SELECT " + COLUMNS + " FROM accounts WHERE id=?")) {
            p.setLong(1, id);
            try (ResultSet r = p.executeQuery()) {
                return r.next() ? row(r) : null;
            }
        }
    }

    public int updateDisplayName(Connection c, long id, String displayName) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "UPDATE accounts SET displayName=? WHERE id=? AND state='ACTIVE'")) {
            p.setString(1, displayName);
            p.setLong(2, id);
            return p.executeUpdate();
        }
    }

    public int updatePassword(Connection c, long id, String passwordHash) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "UPDATE accounts SET passwordHash=? WHERE id=? AND state='ACTIVE'")) {
            p.setString(1, passwordHash);
            p.setLong(2, id);
            return p.executeUpdate();
        }
    }

    /** 状态切换带归属校验：只允许 STUDENT，且不回写 CLOSED。 */
    public int updateStudentState(Connection c, long id, String state) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "UPDATE accounts SET state=? WHERE id=? AND role='STUDENT' AND state IN ('ACTIVE','DISABLED')")) {
            p.setString(1, state);
            p.setLong(2, id);
            return p.executeUpdate();
        }
    }

    /** 注销：只允许本人一次，CLOSED 不可再改。 */
    public int closeAccount(Connection c, long id) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "UPDATE accounts SET state='CLOSED' WHERE id=? AND state='ACTIVE'")) {
            p.setLong(1, id);
            return p.executeUpdate();
        }
    }

    public List<AccountEntity> people(Connection c, long selfId, String keyword, int offset, int limit)
            throws SQLException {
        String filter = keyword == null ? "" : " AND (displayName LIKE ? OR username LIKE ?)";
        String sql = "SELECT " + COLUMNS + " FROM accounts WHERE state='ACTIVE' AND id<>?" + filter
                + " ORDER BY id DESC LIMIT ? OFFSET ?";
        try (PreparedStatement p = c.prepareStatement(sql)) {
            int i = 1;
            p.setLong(i++, selfId);
            if (keyword != null) {
                p.setString(i++, like(keyword));
                p.setString(i++, like(keyword));
            }
            p.setInt(i++, limit);
            p.setInt(i, offset);
            return list(p);
        }
    }

    public long peopleTotal(Connection c, long selfId, String keyword) throws SQLException {
        String filter = keyword == null ? "" : " AND (displayName LIKE ? OR username LIKE ?)";
        String sql = "SELECT COUNT(*) FROM accounts WHERE state='ACTIVE' AND id<>?" + filter;
        try (PreparedStatement p = c.prepareStatement(sql)) {
            int i = 1;
            p.setLong(i++, selfId);
            if (keyword != null) {
                p.setString(i++, like(keyword));
                p.setString(i, like(keyword));
            }
            try (ResultSet r = p.executeQuery()) {
                return r.next() ? r.getLong(1) : 0L;
            }
        }
    }

    public List<AccountEntity> students(Connection c, int offset, int limit) throws SQLException {
        String sql = "SELECT " + COLUMNS + " FROM accounts WHERE role='STUDENT' AND state IN ('ACTIVE','DISABLED')"
                + " ORDER BY id DESC LIMIT ? OFFSET ?";
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, limit);
            p.setInt(2, offset);
            return list(p);
        }
    }

    public long studentsTotal(Connection c) throws SQLException {
        String sql = "SELECT COUNT(*) FROM accounts WHERE role='STUDENT' AND state IN ('ACTIVE','DISABLED')";
        try (PreparedStatement p = c.prepareStatement(sql); ResultSet r = p.executeQuery()) {
            return r.next() ? r.getLong(1) : 0L;
        }
    }

    private static List<AccountEntity> list(PreparedStatement p) throws SQLException {
        try (ResultSet r = p.executeQuery()) {
            List<AccountEntity> rows = new ArrayList<>();
            while (r.next()) {
                rows.add(row(r));
            }
            return rows;
        }
    }

    private static AccountEntity row(ResultSet r) throws SQLException {
        return new AccountEntity(
                r.getLong("id"),
                r.getString("username"),
                r.getString("displayName"),
                r.getString("passwordHash"),
                r.getString("role"),
                r.getString("state"));
    }

    /** 关键字按字面匹配：转义 LIKE 通配符，避免用户输入变成模式。 */
    private static String like(String keyword) {
        StringBuilder b = new StringBuilder(keyword.length() + 4).append('%');
        for (char ch : keyword.toCharArray()) {
            if (ch == '%' || ch == '_' || ch == '\\') {
                b.append('\\');
            }
            b.append(ch);
        }
        return b.append('%').toString();
    }
}
