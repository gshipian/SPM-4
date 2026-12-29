package edu.spm.model.account;

/** accounts 表行。只承载数据，不含业务规则。 */
public record AccountEntity(
        long id,
        String username,
        String displayName,
        String passwordHash,
        String role,
        String state) {
}
