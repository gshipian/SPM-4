package edu.spm.controller.account;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.*;
import java.io.IOException;
import edu.spm.common.Api;
@WebServlet("/api/v1/account/*")
public class AccountServlet extends HttpServlet {
 protected void service(HttpServletRequest q,HttpServletResponse r)throws IOException {
  Api.send(r,501,"B 模块尚未实现",null);
 }
}
