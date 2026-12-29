package edu.spm.controller.community;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.*;
import java.io.IOException;
import edu.spm.common.Api;
@WebServlet("/api/v1/community/*")
public class CommunityServlet extends HttpServlet {
 protected void service(HttpServletRequest q,HttpServletResponse r)throws IOException {
  Api.send(r,501,"G 模块尚未实现",null);
 }
}
