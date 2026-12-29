package edu.spm.common;
import java.sql.*;
public final class Db {
 public static Connection open() throws SQLException {
  String u=System.getenv("SPM_DB_URL"),n=System.getenv("SPM_DB_USER"),p=System.getenv("SPM_DB_PASSWORD");
  if(u==null||n==null||p==null) throw new SQLException("数据库环境变量未配置");
  return DriverManager.getConnection(u,n,p);
 }
}
