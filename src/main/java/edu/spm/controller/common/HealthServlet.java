package edu.spm.controller.common;

import com.google.gson.Gson;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.util.Map;

@WebServlet("/api/v1/health")
public class HealthServlet extends HttpServlet {

    private final Gson gson = new Gson();

    @Override
    protected void doGet(
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {

        response.setContentType(
                "application/json;charset=UTF-8"
        );

        Map<String, Object> result = Map.of(
                "code", 0,
                "message", "服务运行正常",
                "data", Map.of(
                        "status", "UP"
                )
        );

        response.getWriter().write(
                gson.toJson(result)
        );
    }
}