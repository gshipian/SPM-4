package edu.spm.service.account;
import edu.spm.model.Actor;
import edu.spm.service.Identity;
import java.sql.SQLException;
import edu.spm.dao.account.IdentityDao;
public final class AccountIdentity implements Identity {
 public Actor active(long id)throws SQLException{return new IdentityDao().active(id);}
}
