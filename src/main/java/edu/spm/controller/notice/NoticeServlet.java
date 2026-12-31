package edu.spm.controller.notice;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.*;
import jakarta.servlet.ServletException;
import java.io.IOException;
import com.google.gson.*;
import java.sql.SQLException;

import edu.spm.common.Api;
import edu.spm.common.Auth;
import edu.spm.exception.Problem;
import edu.spm.model.notice.NoticeDto;
import edu.spm.service.notice.NoticeService;

@WebServlet("/api/v1/notice/*")
public class NoticeServlet extends HttpServlet {

    private final NoticeService service = new NoticeService();

    @Override
    protected void service(HttpServletRequest q,
                           HttpServletResponse r)
            throws IOException, ServletException {

        String path = q.getPathInfo();
        String method = q.getMethod();
        var actor = Auth.actor(q);

        Object data;

        try {
            switch (method + " " + path) {

                case "POST /publish" -> {
                    var req = strictJson(
                        q.getReader(), NoticeDto.Publish.class);
                    data = service.publish(actor, req);
                }

                case "PUT /edit" -> {
                    var req = strictJson(
                        q.getReader(), NoticeDto.Edit.class);
                    data = service.edit(actor, req);
                }

                case "PUT /pin" -> {
                    var req = strictJson(
                        q.getReader(), NoticeDto.Pin.class);
                    data = service.pin(actor, req);
                }

                case "DELETE /item" -> {
                    long id = Long.parseLong(q.getParameter("id"));
                    data = service.delete(actor, id);
                }

                case "GET /list" -> {
                    String keyword = q.getParameter("keyword");
                    int page = number(q.getParameter("page"), 1);
                    int size = number(q.getParameter("size"), 10);
                    data = service.list(keyword, page, size);
                }

                case "GET /item" -> {
                    long id = Long.parseLong(q.getParameter("id"));
                    data = service.item(id);
                }

                default -> { if (java.util.Set.of("/publish", "/edit", "/pin", "/item", "/list").contains(path == null ? "" : path)) { r.setHeader("Allow", switch (path) { case "/publish" -> "POST"; case "/edit", "/pin" -> "PUT"; case "/item" -> "GET, DELETE"; default -> "GET"; }); throw new Problem(405, "请求方法不允许"); } throw new Problem(404, "接口不存在"); }
            }

            Api.send(r, 200, "成功", data);

        } catch (NumberFormatException e) { throw new Problem(400, "参数错误"); } catch (SQLException e) {
            throw new ServletException("数据库操作失败", e);
        }
    }

    private int number(String value, int fallback) {
        return value == null
            ? fallback
            : Integer.parseInt(value);
    }

private <T> T strictJson(java.io.Reader reader, Class<T> type) { try { Gson gson = new GsonBuilder().setStrictness(Strictness.STRICT).create(); JsonElement element = gson.fromJson(reader, JsonElement.class); if (element == null || !element.isJsonObject()) throw new Problem(400, "参数错误"); JsonObject obj = element.getAsJsonObject(); var fields = type.getRecordComponents(); if (obj.size() != fields.length) throw new Problem(400, "参数错误"); for (var field : fields) { JsonElement value = obj.get(field.getName()); if (value == null || !value.isJsonPrimitive()) throw new Problem(400, "参数错误"); JsonPrimitive p = value.getAsJsonPrimitive(); if (field.getType() == String.class && !p.isString()) throw new Problem(400, "参数错误"); if (field.getType() == Boolean.class && !p.isBoolean()) throw new Problem(400, "参数错误"); if (field.getType() == Long.class) { if (!p.isNumber() || !p.getAsString().matches("[0-9]+")) throw new Problem(400, "参数错误"); long id = Long.parseLong(p.getAsString()); if (id <= 0 || id > 9007199254740991L) throw new Problem(400, "Invalid id"); } } return gson.fromJson(obj, type); } catch (JsonParseException | NumberFormatException e) { throw new Problem(400, "参数错误"); } }
}