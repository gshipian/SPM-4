package edu.spm.controller.account;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import edu.spm.common.Api;
import edu.spm.common.Auth;
import edu.spm.exception.Problem;
import edu.spm.model.Actor;
import edu.spm.model.account.AccountDto;
import edu.spm.model.account.AccountEntity;
import edu.spm.service.account.AccountService;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import java.io.IOException;
import java.io.Reader;
import java.math.BigDecimal;
import java.util.Set;

/** B 模块入口：按 method + pathInfo 分派，只做入参解析与装配，业务在 AccountService。 */
@WebServlet("/api/v1/account/*")
public class AccountServlet extends HttpServlet {

    private static final AccountService SERVICE = new AccountService();

    private static final Set<String> REGISTER_FIELDS = Set.of("username", "password", "displayName");
    private static final Set<String> LOGIN_FIELDS = Set.of("username", "password");
    private static final Set<String> PROFILE_FIELDS = Set.of("displayName");
    private static final Set<String> PASSWORD_FIELDS = Set.of("password", "newPassword");
    private static final Set<String> STATUS_FIELDS = Set.of("studentId", "state");

    /** 契约：GET/DELETE 参数只在 query，未在契约中定义的参数一律 400。 */
    private static final Set<String> NO_QUERY = Set.of();
    private static final Set<String> PAGE_QUERY = Set.of("page", "size");
    private static final Set<String> PEOPLE_QUERY = Set.of("keyword", "page", "size");
    private static final Set<String> CLOSE_QUERY = Set.of("password");

    /** 契约：JSON 数字不超过 9007199254740991（2^53-1）；主键性质的整数同时要求 >= 1。 */
    private static final long JSON_ID_MAX = 9007199254740991L;

    @Override
    protected void service(HttpServletRequest q, HttpServletResponse r) throws IOException {
        String path = q.getPathInfo() == null ? "" : q.getPathInfo();
        String method = q.getMethod();
        switch (path) {
            case "/register" -> {
                requireVerb(method, "POST");
                query(q, NO_QUERY);
                JsonObject body = body(q, REGISTER_FIELDS);
                Api.send(r, 200, "成功", SERVICE.register(new AccountDto.Register(
                        text(body, "username"), text(body, "password"), text(body, "displayName"))));
            }
            case "/login" -> {
                requireVerb(method, "POST");
                query(q, NO_QUERY);
                JsonObject body = body(q, LOGIN_FIELDS);
                AccountEntity account = SERVICE.authenticate(new AccountDto.Login(
                        text(body, "username"), text(body, "password")));
                Auth.login(q, account.id());
                Api.send(r, 200, "成功", AccountService.self(account));
            }
            case "/logout" -> {
                requireVerb(method, "POST");
                query(q, NO_QUERY);
                emptyOrEmptyObject(q);
                invalidate(q);
                Api.send(r, 200, "成功", new AccountDto.Ok(true));
            }
            case "/me" -> {
                if ("GET".equals(method)) {
                    query(q, NO_QUERY);
                    Api.send(r, 200, "成功", AccountService.self(Auth.actor(q)));
                } else if ("DELETE".equals(method)) {
                    query(q, CLOSE_QUERY);
                    Actor me = Auth.actor(q);
                    SERVICE.close(me.id(), required(q.getParameter("password")));
                    invalidate(q);
                    Api.send(r, 200, "成功", new AccountDto.Ok(true));
                } else {
                    throw new Problem(405, "动词不符");
                }
            }
            case "/profile" -> {
                requireVerb(method, "PUT");
                query(q, NO_QUERY);
                Actor me = Auth.actor(q);
                JsonObject body = body(q, PROFILE_FIELDS);
                Api.send(r, 200, "成功", SERVICE.updateProfile(me.id(),
                        new AccountDto.Profile(text(body, "displayName"))));
            }
            case "/password" -> {
                requireVerb(method, "PUT");
                query(q, NO_QUERY);
                Actor me = Auth.actor(q);
                JsonObject body = body(q, PASSWORD_FIELDS);
                SERVICE.updatePassword(me.id(), new AccountDto.Password(
                        text(body, "password"), text(body, "newPassword")));
                invalidate(q);
                Api.send(r, 200, "成功", new AccountDto.Ok(true));
            }
            case "/people" -> {
                requireVerb(method, "GET");
                query(q, PEOPLE_QUERY);
                Actor me = Auth.actor(q);
                Api.send(r, 200, "成功", SERVICE.people(me.id(), q.getParameter("keyword"),
                        page(q), size(q)));
            }
            case "/students" -> {
                requireVerb(method, "GET");
                query(q, PAGE_QUERY);
                Actor me = Auth.actor(q);
                Auth.teacher(me);
                Api.send(r, 200, "成功", SERVICE.students(page(q), size(q)));
            }
            case "/status" -> {
                requireVerb(method, "PUT");
                query(q, NO_QUERY);
                Actor me = Auth.actor(q);
                Auth.teacher(me);
                JsonObject body = body(q, STATUS_FIELDS);
                SERVICE.setStudentState(number(body, "studentId", 1, JSON_ID_MAX), text(body, "state"));
                Api.send(r, 200, "成功", new AccountDto.Ok(true));
            }
            default -> throw new Problem(404, "接口不存在");
        }
    }

    // ---------- 入参解析 ----------

    private static void requireVerb(String method, String expected) {
        if (!expected.equals(method)) {
            throw new Problem(405, "动词不符");
        }
    }

    /** 只接受契约里列出的 query 参数。 */
    private static void query(HttpServletRequest q, Set<String> allowed) {
        for (String key : q.getParameterMap().keySet()) {
            if (!allowed.contains(key)) {
                throw new Problem(400, "参数错误");
            }
        }
    }

    private static JsonObject body(HttpServletRequest q, Set<String> allowed) throws IOException {
        String raw = readText(q);
        JsonElement root;
        try {
            root = JsonParser.parseString(raw);
        } catch (JsonParseException | IllegalStateException e) {
            throw new Problem(400, "参数错误");
        }
        if (root == null || !root.isJsonObject()) {
            throw new Problem(400, "参数错误");
        }
        JsonObject object = root.getAsJsonObject();
        for (String key : object.keySet()) {
            if (!allowed.contains(key)) {
                throw new Problem(400, "参数错误");
            }
        }
        return object;
    }

    /** 退出接口：允许无请求体或空对象 {}，出现任何字段即 400（调用方须在通过校验后才销毁会话）。 */
    private static void emptyOrEmptyObject(HttpServletRequest q) throws IOException {
        String raw = readText(q).trim();
        if (raw.isEmpty()) {
            return;
        }
        JsonElement root;
        try {
            root = JsonParser.parseString(raw);
        } catch (JsonParseException | IllegalStateException e) {
            throw new Problem(400, "参数错误");
        }
        if (root == null || !root.isJsonObject() || !root.getAsJsonObject().keySet().isEmpty()) {
            throw new Problem(400, "参数错误");
        }
    }

    private static String readText(HttpServletRequest q) throws IOException {
        StringBuilder sb = new StringBuilder();
        try (Reader reader = q.getReader()) {
            char[] buffer = new char[4096];
            int n;
            while ((n = reader.read(buffer)) > 0) {
                sb.append(buffer, 0, n);
            }
        }
        return sb.toString();
    }

    private static String text(JsonObject body, String key) {
        JsonElement e = body.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
            throw new Problem(400, "参数错误");
        }
        return e.getAsString();
    }

    private static long number(JsonObject body, String key, long min, long max) {
        JsonElement e = body.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            throw new Problem(400, "参数错误");
        }
        try {
            BigDecimal value = e.getAsBigDecimal();
            if (value.stripTrailingZeros().scale() > 0) {
                throw new Problem(400, "参数错误");
            }
            long number = value.longValueExact();
            if (number < min || number > max) {
                throw new Problem(400, "参数错误");
            }
            return number;
        } catch (ArithmeticException | NumberFormatException e2) {
            throw new Problem(400, "参数错误");
        }
    }

    private static String required(String value) {
        if (value == null || value.isEmpty()) {
            throw new Problem(400, "参数错误");
        }
        return value;
    }

    private static void invalidate(HttpServletRequest q) {
        HttpSession session = q.getSession(false);
        if (session != null) {
            session.invalidate();
        }
    }

    private static int page(HttpServletRequest q) {
        return positive(q.getParameter("page"), 1, Integer.MAX_VALUE, "参数错误");
    }

    private static int size(HttpServletRequest q) {
        return positive(q.getParameter("size"), 10, 50, "参数错误");
    }

    /** 参数缺省（null）取默认值；显式空值（page=、page=%20）与非法数值一律 400。 */
    private static int positive(String raw, int fallback, int max, String message) {
        if (raw == null) {
            return fallback;
        }
        String value = raw.trim();
        if (value.isEmpty()) {
            throw new Problem(400, message);
        }
        try {
            int parsed = Integer.parseInt(value);
            if (parsed < 1 || parsed > max) {
                throw new Problem(400, message);
            }
            return parsed;
        } catch (NumberFormatException e) {
            throw new Problem(400, message);
        }
    }
}
