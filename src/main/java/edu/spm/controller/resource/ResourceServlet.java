package edu.spm.controller.resource;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.*;
import java.io.IOException;
import edu.spm.common.Api;
@WebServlet("/api/v1/resource/*")
public class ResourceServlet extends HttpServlet {
 protected void service(HttpServletRequest q,HttpServletResponse r)throws IOException {
  Api.send(r,501,"C 模块尚未实现",null);
 }
}
