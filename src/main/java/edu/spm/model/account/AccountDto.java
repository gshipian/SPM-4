package edu.spm.model.account;

import java.util.List;

/** 用户管理模块的请求/响应 DTO。嵌套 record，避免直接序列化实体。 */
public final class AccountDto {

    private AccountDto() {
    }

    /** B01 注册入参。只允许这三个字段，其余字段由 Controller 拒绝。 */
    public record Register(String username, String password, String displayName) {
    }

    /** B02 登录入参。 */
    public record Login(String username, String password) {
    }

    /** B05 修改资料入参。 */
    public record Profile(String displayName) {
    }

    /** B06 修改密码入参。 */
    public record Password(String password, String newPassword) {
    }

    /** B10 启停学生入参。 */
    public record Status(long studentId, String state) {
    }

    /** B01 注册响应。 */
    public record Id(long id) {
    }

    /** B02/B04/B05 身份响应。 */
    public record Self(long id, String username, String displayName, String role) {
    }

    /** B03/B06/B07/B10 响应。 */
    public record Ok(boolean ok) {
    }

    /** B08 私聊对象摘要，不含 username。 */
    public record Person(long id, String displayName, String role) {
    }

    /** B09 学生状态行。 */
    public record Member(long id, String username, String displayName, String role, String state) {
    }

    /** B08/B09 分页响应。 */
    public record Page<T>(List<T> items, int page, int size, long total) {
    }
}
