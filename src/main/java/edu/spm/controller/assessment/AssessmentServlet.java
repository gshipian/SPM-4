package edu.spm.controller.assessment;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.*;
import java.io.IOException;
import edu.spm.common.Api;
@WebServlet("/api/v1/assessment/*")
public class AssessmentServlet extends HttpServlet {
 protected void service(HttpServletRequest q,HttpServletResponse r)throws IOException {
  Api.send(r,501,"D 模块尚未实现",null);
 }
}
