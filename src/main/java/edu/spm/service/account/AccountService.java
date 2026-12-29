package edu.spm.service.account;

import edu.spm.common.Db;
import edu.spm.dao.account.AccountDao;
import edu.spm.exception.Problem;
import edu.spm.model.Actor;
import edu.spm.model.account.AccountDto;
import edu.spm.model.account.AccountEntity;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 1.0 用户管理业务层：校验、权限归属复核、密码摘要与事务。
 * 只通过 AccountDao 访问持久层；身份端口见 {@link AccountIdentity}。
 */
public final class AccountService {

    /** 单课站点：课程 1 为 A 提供的固定课程，所有 ACTIVE 学生自动属于该课。 */
    static final long COURSE_ID = 1L;

    private static final String ROLE_STUDENT = "STUDENT";
    private static final String ACTIVE = "ACTIVE";
    private static final String DISABLED = "DISABLED";
    private static final String CLOSED = "CLOSED";

    private static final Pattern USERNAME = Pattern.compile("[a-z0-9_]{4,32}");
    private static final int USERNAME_MAX = 32;
    private static final int DISPLAY_MAX = 60;
    private static final int PASSWORD_MIN = 8;
    private static final int PASSWORD_MAX = 64;

    private static final int SALT_BYTES = 16;
    private static final int ITERATIONS = 600_000;
    private static final int KEY_BITS = 256;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final AccountDao dao = new AccountDao();

    // ---------- B01 注册 ----------

    public AccountDto.Id register(AccountDto.Register in) {
        String username = normalizeUsername(in.username());
        String displayName = requireDisplayName(in.displayName());
        String raw = requirePassword(in.password());
        String hash = hashPassword(raw);
        try (Connection c = Db.open()) {
            c.setAutoCommit(false);
            try {
                if (dao.existsUsername(c, username)) {
                    throw new Problem(409, "用户名已被占用");
                }
                long id = dao.insert(c, username, displayName, hash);
                c.commit();
                return new AccountDto.Id(id);
            } catch (Problem e) {
                c.rollback();
                throw e;
            } catch (SQLIntegrityConstraintViolationException e) {
                c.rollback();
                throw new Problem(409, "用户名已被占用");
            } catch (SQLException e) {
                c.rollback();
                throw fail(e);
            }
        } catch (SQLException e) {
            throw fail(e);
        }
    }

    // ---------- B02 登录 ----------

    /** 只做校验与实体验证；会话写入由 Controller 调 Auth.login 完成。 */
    public AccountEntity authenticate(AccountDto.Login in) {
        String username = trimLower(in.username());
        String raw = in.password() == null ? "" : in.password();
        if (username.isEmpty() || raw.isEmpty()) {
            throw new Problem(400, "参数错误");
        }
        try (Connection c = Db.open()) {
            AccountEntity a = dao.byUsername(c, username);
            boolean matched = a != null && verifyPassword(raw, a.passwordHash());
            if (!matched || !ACTIVE.equals(a.state())) {
                throw new Problem(401, "用户名或密码错误");
            }
            return a;
        } catch (SQLException e) {
            throw fail(e);
        }
    }

    // ---------- B05 资料 / B06 密码 / B07 注销 ----------

    public AccountDto.Self updateProfile(long id, AccountDto.Profile in) {
        String displayName = requireDisplayName(in.displayName());
        try (Connection c = Db.open()) {
            c.setAutoCommit(false);
            try {
                if (dao.updateDisplayName(c, id, displayName) != 1) {
                    throw new Problem(404, "账号不存在");
                }
                AccountEntity a = dao.byId(c, id);
                c.commit();
                return self(a);
            } catch (Problem e) {
                c.rollback();
                throw e;
            } catch (SQLException e) {
                c.rollback();
                throw fail(e);
            }
        } catch (SQLException e) {
            throw fail(e);
        }
    }

    public void updatePassword(long id, AccountDto.Password in) {
        String old = in.password() == null ? "" : in.password();
        String fresh = requirePassword(in.newPassword());
        try (Connection c = Db.open()) {
            c.setAutoCommit(false);
            try {
                AccountEntity a = dao.byId(c, id);
                if (a == null || !ACTIVE.equals(a.state())) {
                    throw new Problem(404, "账号不存在");
                }
                if (!verifyPassword(old, a.passwordHash())) {
                    throw new Problem(403, "旧密码不正确");
                }
                if (dao.updatePassword(c, id, hashPassword(fresh)) != 1) {
                    throw new Problem(409, "账号状态不允许修改");
                }
                c.commit();
            } catch (Problem e) {
                c.rollback();
                throw e;
            } catch (SQLException e) {
                c.rollback();
                throw fail(e);
            }
        } catch (SQLException e) {
            throw fail(e);
        }
    }

    public void close(long id, String password) {
        String raw = password == null ? "" : password;
        if (raw.isEmpty()) {
            throw new Problem(400, "参数错误");
        }
        try (Connection c = Db.open()) {
            c.setAutoCommit(false);
            try {
                AccountEntity a = dao.byId(c, id);
                if (a == null) {
                    throw new Problem(404, "账号不存在");
                }
                if (CLOSED.equals(a.state())) {
                    throw new Problem(409, "账号已注销");
                }
                if (!verifyPassword(raw, a.passwordHash())) {
                    throw new Problem(403, "密码不正确");
                }
                if (dao.closeAccount(c, id) != 1) {
                    throw new Problem(409, "账号状态不允许注销");
                }
                c.commit();
            } catch (Problem e) {
                c.rollback();
                throw e;
            } catch (SQLException e) {
                c.rollback();
                throw fail(e);
            }
        } catch (SQLException e) {
            throw fail(e);
        }
    }

    // ---------- B08 私聊对象 / B09 学生列表 / B10 启停 ----------

    public AccountDto.Page<AccountDto.Person> people(long selfId, String keyword, int page, int size) {
        requirePage(page, size);
        String kw = keyword == null ? null : requireKeyword(keyword);
        int offset = (page - 1) * size;
        try (Connection c = Db.open()) {
            List<AccountDto.Person> items = new ArrayList<>();
            for (AccountEntity a : dao.people(c, selfId, kw, offset, size)) {
                items.add(new AccountDto.Person(a.id(), a.displayName(), a.role()));
            }
            return new AccountDto.Page<>(items, page, size, dao.peopleTotal(c, selfId, kw));
        } catch (SQLException e) {
            throw fail(e);
        }
    }

    public AccountDto.Page<AccountDto.Member> students(int page, int size) {
        requirePage(page, size);
        int offset = (page - 1) * size;
        try (Connection c = Db.open()) {
            List<AccountDto.Member> items = new ArrayList<>();
            for (AccountEntity a : dao.students(c, offset, size)) {
                items.add(new AccountDto.Member(a.id(), a.username(), a.displayName(), a.role(), a.state()));
            }
            return new AccountDto.Page<>(items, page, size, dao.studentsTotal(c));
        } catch (SQLException e) {
            throw fail(e);
        }
    }

    public void setStudentState(long studentId, String state) {
        if (!ACTIVE.equals(state) && !DISABLED.equals(state)) {
            throw new Problem(400, "参数错误");
        }
        if (studentId <= 0) {
            throw new Problem(400, "参数错误");
        }
        try (Connection c = Db.open()) {
            c.setAutoCommit(false);
            try {
                AccountEntity a = dao.byId(c, studentId);
                if (a == null || !ROLE_STUDENT.equals(a.role())) {
                    throw new Problem(404, "学生不存在");
                }
                if (CLOSED.equals(a.state())) {
                    throw new Problem(409, "账号已注销");
                }
                if (dao.updateStudentState(c, studentId, state) != 1) {
                    throw new Problem(409, "状态冲突");
                }
                c.commit();
            } catch (Problem e) {
                c.rollback();
                throw e;
            } catch (SQLException e) {
                c.rollback();
                throw fail(e);
            }
        } catch (SQLException e) {
            throw fail(e);
        }
    }

    // ---------- 校验 ----------

    static String normalizeUsername(String raw) {
        String name = trimLower(raw);
        if (name.isEmpty() || name.length() > USERNAME_MAX || !USERNAME.matcher(name).matches()) {
            throw new Problem(400, "参数错误");
        }
        return name;
    }

    static String requireDisplayName(String raw) {
        String name = raw == null ? "" : raw.trim();
        if (name.isEmpty() || name.length() > DISPLAY_MAX) {
            throw new Problem(400, "参数错误");
        }
        return name;
    }

    static String requirePassword(String raw) {
        if (raw == null || raw.length() < PASSWORD_MIN || raw.length() > PASSWORD_MAX) {
            throw new Problem(400, "参数错误");
        }
        return raw;
    }

    static String requireKeyword(String raw) {
        String kw = raw == null ? "" : raw.trim();
        if (kw.isEmpty() || kw.length() > 50) {
            throw new Problem(400, "参数错误");
        }
        return kw;
    }

    static void requirePage(int page, int size) {
        if (page < 1 || size < 1 || size > 50 || (long) page * size > Integer.MAX_VALUE) {
            throw new Problem(400, "参数错误");
        }
    }

    private static String trimLower(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    // ---------- 密码摘要：PBKDF2WithHmacSHA256，600000 次，盐与结果各 16/32 字节小写 hex ----------

    static String hashPassword(String raw) {
        byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        return hex(salt) + ":" + hex(pbkdf2(raw, salt));
    }

    static boolean verifyPassword(String raw, String stored) {
        if (raw == null || stored == null) {
            return false;
        }
        int split = stored.indexOf(':');
        if (split <= 0 || split == stored.length() - 1) {
            return false;
        }
        byte[] salt = unhex(stored.substring(0, split));
        byte[] expected = unhex(stored.substring(split + 1));
        if (salt == null || expected == null) {
            return false;
        }
        return MessageDigest.isEqual(expected, pbkdf2(raw, salt));
    }

    private static byte[] pbkdf2(String raw, byte[] salt) {
        PBEKeySpec spec = new PBEKeySpec(raw.toCharArray(), salt, ITERATIONS, KEY_BITS);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("密码摘要算法不可用", e);
        } finally {
            spec.clearPassword();
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder b = new StringBuilder(bytes.length * 2);
        for (byte v : bytes) {
            b.append(Character.forDigit((v >> 4) & 0xF, 16)).append(Character.forDigit(v & 0xF, 16));
        }
        return b.toString();
    }

    private static byte[] unhex(String text) {
        if (text.length() % 2 != 0) {
            return null;
        }
        byte[] out = new byte[text.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int high = Character.digit(text.charAt(i * 2), 16);
            int low = Character.digit(text.charAt(i * 2 + 1), 16);
            if (high < 0 || low < 0) {
                return null;
            }
            out[i] = (byte) ((high << 4) | low);
        }
        return out;
    }

    // ---------- 映射与异常 ----------

    public static AccountDto.Self self(AccountEntity a) {
        return new AccountDto.Self(a.id(), a.username(), a.displayName(), a.role());
    }

    /** 当前身份由 Guard 回查后放入 actor，me 直接复用，避免多一次查询。 */
    public static AccountDto.Self self(Actor a) {
        return new AccountDto.Self(a.id(), a.username(), a.displayName(), a.role());
    }

    static IllegalStateException fail(SQLException e) {
        return new IllegalStateException("数据库访问失败", e);
    }
}
