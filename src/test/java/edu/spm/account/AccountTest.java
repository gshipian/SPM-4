package edu.spm.account;

import edu.spm.common.Db;
import edu.spm.exception.Problem;
import edu.spm.model.account.AccountDto;
import edu.spm.model.account.AccountEntity;
import edu.spm.service.account.AccountService;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Locale;

/**
 * 1.0 用户管理 Java 自测（无 JUnit，直接 main）。
 * 需要真实本地 MySQL 与四个环境变量：SPM_DB_URL / SPM_DB_USER / SPM_DB_PASSWORD（SPM_FILES 不需要）。
 * 只增删本次用例创建的 bjava* 账号，不动演示数据；无论成败都在 finally 清理。
 */
public final class AccountTest {

    private static final AccountService SERVICE = new AccountService();
    private static final String PREFIX = "bjava";

    private static int passed;
    private static int failed;
    private static String suffix;

    public static void main(String[] args) {
        suffix = String.valueOf(LocalDateTime.now().getNano() % 100000);
        String username = PREFIX + suffix;
        String password = "Spm4Java!26";
        String changed = "Spm4Java!27";
        long id;

        try {
            AccountDto.Id created = SERVICE.register(
                    new AccountDto.Register(username, password, "Java 自测"));
            id = created.id();
            check("注册返回正主键", id > 0, "id=" + id);

            check("重复注册 409", problemStatus(() -> SERVICE.register(
                    new AccountDto.Register(username, password, "Java 自测"))) == 409);

            AccountEntity a = SERVICE.authenticate(new AccountDto.Login(username, password));
            check("登录命中账号", a.id() == id && "STUDENT".equals(a.role()) && "ACTIVE".equals(a.state()), a.toString());
            check("错误口令 401", problemStatus(() -> SERVICE.authenticate(
                    new AccountDto.Login(username, "wrong-password"))) == 401);
            check("摘要为 32+64 位 hex",
                    a.passwordHash().matches("[0-9a-f]{32}:[0-9a-f]{64}"), a.passwordHash());

            check("未确认昵称为空被拒 400", problemStatus(() -> SERVICE.updateProfile(
                    id, new AccountDto.Profile("  "))) == 400);
            AccountDto.Self self = SERVICE.updateProfile(id, new AccountDto.Profile("Java 自测改"));
            check("改资料回显新昵称", "Java 自测改".equals(self.displayName()), self.toString());

            check("旧密码错误 403", problemStatus(() -> SERVICE.updatePassword(
                    id, new AccountDto.Password("wrong-password", changed))) == 403);
            SERVICE.updatePassword(id, new AccountDto.Password(password, changed));
            check("改密后新口令可登录", SERVICE.authenticate(
                    new AccountDto.Login(username, changed)).id() == id);
            check("改密后旧口令 401", problemStatus(() -> SERVICE.authenticate(
                    new AccountDto.Login(username, password))) == 401);

            AccountDto.Page<AccountDto.Person> page = SERVICE.people(id, null, 1, 50);
            check("people 不含自己", page.items().stream().noneMatch(p -> p.id() == id), "size=" + page.items().size());
            check("people 分页字段自洽", page.page() == 1 && page.size() == 50 && page.total() >= 0, page.toString());

            AccountDto.Page<AccountDto.Member> students = SERVICE.students(1, 50);
            check("students 只含学生且含本次账号",
                    students.items().stream().anyMatch(m -> m.id() == id)
                            && students.items().stream().allMatch(m -> "STUDENT".equals(m.role())),
                    "total=" + students.total());

            check("非法状态 400", problemStatus(() -> SERVICE.setStudentState(id, "CLOSED")) == 400);
            check("studentId=0 被拒 400", problemStatus(() -> SERVICE.setStudentState(0, "DISABLED")) == 400);
            check("studentId 负数被拒 400", problemStatus(() -> SERVICE.setStudentState(-1, "DISABLED")) == 400);
            check("分页 page=0 被拒 400", problemStatus(() -> { SERVICE.students(0, 10); }) == 400);
            check("分页 size=51 被拒 400", problemStatus(() -> { SERVICE.students(1, 51); }) == 400);
            SERVICE.setStudentState(id, "DISABLED");
            check("停用后登录 401", problemStatus(() -> SERVICE.authenticate(
                    new AccountDto.Login(username, changed))) == 401);
            SERVICE.setStudentState(id, "ACTIVE");
            check("启用后登录恢复", SERVICE.authenticate(new AccountDto.Login(username, changed)).id() == id);

            check("注销密码错误 403", problemStatus(() -> SERVICE.close(id, "wrong-password")) == 403);
            SERVICE.close(id, changed);
            check("注销后登录 401", problemStatus(() -> SERVICE.authenticate(
                    new AccountDto.Login(username, changed))) == 401);
            check("注销后又注销 409", problemStatus(() -> SERVICE.close(id, changed)) == 409);
            check("注销后用户名不可复用 409", problemStatus(() -> SERVICE.register(
                    new AccountDto.Register(username, changed, "复用"))) == 409);
        } catch (RuntimeException e) {
            failed++;
            System.out.println("FAIL 异常中断：" + e);
            e.printStackTrace(System.out);
        } finally {
            cleanup();
            System.out.println();
            System.out.println("通过 " + passed + "，失败 " + failed);
            if (failed > 0) {
                System.exit(1);
            }
        }
    }

    private static int problemStatus(Runnable action) {
        try {
            action.run();
            return -1;
        } catch (Problem e) {
            return e.status;
        }
    }

    private static void check(String name, boolean ok) {
        check(name, ok, "");
    }

    private static void check(String name, boolean ok, String detail) {
        if (ok) {
            passed++;
            System.out.println("PASS " + name);
        } else {
            failed++;
            System.out.println("FAIL " + name + (detail.isEmpty() ? "" : " | " + detail));
        }
    }

    /** 只清本次前缀账号；含 CLOSED 行，避免残留数据影响复跑。 */
    private static void cleanup() {
        String sql = "DELETE FROM accounts WHERE username LIKE ?";
        try (Connection c = Db.open(); PreparedStatement p = c.prepareStatement(sql)) {
            p.setString(1, PREFIX + "%");
            int removed = p.executeUpdate();
            System.out.println("清理自测账号 " + removed + " 行（前缀 " + PREFIX.toUpperCase(Locale.ROOT) + "）");
        } catch (SQLException e) {
            System.out.println("清理失败，请手工删除 username 以 " + PREFIX + " 开头的账号：" + e.getMessage());
        }
    }
}
