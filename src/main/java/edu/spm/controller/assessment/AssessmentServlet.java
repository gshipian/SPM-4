package edu.spm.controller.assessment;

import com.google.gson.Strictness;
import com.google.gson.stream.*;
import edu.spm.common.*;
import edu.spm.exception.Problem;
import edu.spm.model.assessment.AssessmentDto.*;
import edu.spm.service.assessment.AssessmentService;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.sql.SQLException;
import java.util.*;

@WebServlet("/api/v1/assessment/*")
public class AssessmentServlet extends HttpServlet {
    private final AssessmentService service = new AssessmentService();
    private static final Map<String,String> METHODS = Map.of(
        "/publish","POST", "/edit","PUT", "/list","GET", "/item","GET", "/submit","POST",
        "/revise","PUT", "/mine","GET", "/submissions","GET", "/grade","PUT", "/stats","GET");

    private static Problem bad() { return new Problem(400, "请求字段或类型错误"); }

    private static long number(String raw, long min, long max) {
        if (!raw.matches("[0-9]{1,16}")) throw bad();
        long n = Long.parseLong(raw);
        if (n < min || n > max) throw bad();
        return n;
    }

    private static long id(String raw) { return number(raw, 1, 9007199254740991L); }

    // 严格区分 JSON 数字和字符串，并拒绝重复键、空值及超出契约的嵌套。
    private static Map<String,Object> read(JsonReader r, Set<String> fields) throws IOException {
        Map<String,Object> values = new HashMap<>();
        r.beginObject();
        while (r.hasNext()) {
            String key = r.nextName();
            if (!fields.contains(key) || values.containsKey(key)) throw bad();
            Object value;
            if (Set.of("options","questions","answers").contains(key)) {
                List<Object> list = new ArrayList<>();
                r.beginArray();
                while (r.hasNext()) {
                    if (list.size() >= 20) throw bad();
                    list.add(switch (key) {
                        case "options" -> string(r);
                        case "questions" -> {
                            var q = read(r, Set.of("prompt","options","correctIndex"));
                            yield new Draft((String)q.get("prompt"), array(q,"options"), (int)q.get("correctIndex"));
                        }
                        default -> {
                            var a = read(r, Set.of("questionId","index"));
                            yield new Answer((long)a.get("questionId"), (int)a.get("index"));
                        }
                    });
                }
                r.endArray();
                value = list;
            } else if (Set.of("id","activityId","questionId","score","index","correctIndex").contains(key)) {
                if (r.peek() != JsonToken.NUMBER) throw bad();
                if (key.endsWith("Id") || key.equals("id")) value = id(r.nextString());
                else value = (int)number(r.nextString(), 0, 100);
            } else value = string(r);
            values.put(key, value);
        }
        r.endObject();
        if (!values.keySet().equals(fields)) throw bad();
        return values;
    }

    private static String string(JsonReader r) throws IOException {
        if (r.peek() != JsonToken.STRING) throw bad();
        return r.nextString().strip();
    }

    @SuppressWarnings("unchecked")
    private static <T> List<T> array(Map<String,Object> m, String key) { return (List<T>)m.get(key); }

    private static Plan plan(Map<String,Object> m) {
        return new Plan((String)m.get("title"), (String)m.get("description"),
            (String)m.get("dueAt"), array(m,"questions"));
    }

    private static Map<String,Object> body(HttpServletRequest q, String path) throws IOException {
        if (q.getQueryString() != null) throw bad();
        String media = q.getContentType();
        if (media == null || !"application/json".equalsIgnoreCase(media.split(";",2)[0].strip()))
            throw new Problem(415, "请使用 JSON");
        var fields = switch (path) {
            case "/publish" -> Set.of("kind","title","description","dueAt","questions");
            case "/edit" -> Set.of("id","title","description","dueAt","questions");
            case "/submit" -> Set.of("activityId","content","answers");
            case "/revise" -> Set.of("activityId","content");
            case "/grade" -> Set.of("id","score","feedback");
            default -> throw bad();
        };
        try (var r = new JsonReader(q.getReader())) {
            r.setStrictness(Strictness.STRICT);
            var values = read(r, fields);
            if (r.peek() != JsonToken.END_DOCUMENT) throw bad();
            return values;
        } catch (IllegalStateException | IOException e) { throw bad(); }
    }

    private Object query(HttpServletRequest q, String path) throws SQLException {
        var actor = Auth.actor(q);
        var allowed = switch (path) {
            case "/list" -> Set.of("kind","page","size");
            case "/item" -> Set.of("id");
            case "/submissions" -> Set.of("activityId","page","size");
            default -> Set.of("activityId");
        };
        if (q.getContentLengthLong() > 0 || q.getHeader("Transfer-Encoding") != null) throw bad();
        q.getParameterMap().forEach((k,v) -> { if (!allowed.contains(k) || v.length != 1) throw bad(); });
        int page = q.getParameter("page") == null ? 1 : (int)number(q.getParameter("page"),1,Integer.MAX_VALUE);
        int size = q.getParameter("size") == null ? 10 : (int)number(q.getParameter("size"),1,50);
        if (path.equals("/list")) {
            String kind = q.getParameter("kind");
            return service.list(actor, kind == null ? null : kind.strip(), page, size);
        }
        String raw = q.getParameter(path.equals("/item") ? "id" : "activityId");
        if (raw == null) throw bad();
        long key = id(raw);
        return switch (path) {
            case "/item" -> service.item(actor,key);
            case "/mine" -> service.mine(actor,key);
            case "/stats" -> service.stats(actor,key);
            default -> service.submissions(actor,key,page,size);
        };
    }

    @Override protected void service(HttpServletRequest q, HttpServletResponse r)
            throws IOException, ServletException {
        String path = q.getPathInfo();
        if (path == null || !METHODS.containsKey(path)) throw new Problem(404,"接口不存在");
        if (!METHODS.get(path).equals(q.getMethod())) throw new Problem(405,"请求方法错误");
        try {
            Object data;
            if ("GET".equals(q.getMethod())) data = query(q,path);
            else {
                var actor = Auth.actor(q);
                var m = body(q,path);
                data = switch (path) {
                    case "/publish" -> service.publish(actor, (String)m.get("kind"), plan(m));
                    case "/edit" -> service.edit(actor, (long)m.get("id"), plan(m));
                    case "/submit" -> service.submit(actor, new Work((long)m.get("activityId"),
                        (String)m.get("content"), array(m,"answers")));
                    case "/revise" -> service.revise(actor, (long)m.get("activityId"), (String)m.get("content"));
                    default -> service.grade(actor, new Grade((long)m.get("id"),
                        (int)m.get("score"), (String)m.get("feedback")));
                };
            }
            Api.send(r,200,"成功",data);
        } catch (SQLException e) { throw new ServletException(e); }
    }
}
