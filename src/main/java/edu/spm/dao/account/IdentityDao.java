package edu.spm.dao.account;
import edu.spm.model.Actor;
import java.sql.SQLException;
import edu.spm.common.Db;
public final class IdentityDao {
 public Actor active(long id)throws SQLException{
  try(var c=Db.open();var p=c.prepareStatement("SELECT username,displayName,role FROM accounts WHERE id=? AND state='ACTIVE'")){
   p.setLong(1,id);
   try(var r=p.executeQuery()){return r.next()?new Actor(id,r.getString(1),r.getString(2),r.getString(3)):null;}
  }
 }
}
