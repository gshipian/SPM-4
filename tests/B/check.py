#!/usr/bin/env python3
"""SPM-4 · B 模块（1.0 用户管理）接口自检。

只用 Python 标准库：独立 CookieJar 模拟匿名、学生、教师三类会话，逐条显式断言。
真实验收必须针对已部署的 spm4.war 运行，且数据库为演示库（teacher/alice/bob/locked）。

用法：
    python tests/B/check.py
    python tests/B/check.py http://127.0.0.1:8080/spm4

只演示不破坏数据的路径：除临时注册的账号外，不改 alice、teacher 与演示内容；
临时账号在用例末尾注销，用户名随机，重复运行不会撞名。
"""

import http.cookiejar
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

BASE = (sys.argv[1] if len(sys.argv) > 1 else os.environ.get("SPM_BASE", "http://127.0.0.1:8080/spm4"))
BASE = BASE.rstrip("/")
API = BASE + "/api/v1/"
DEMO_PASSWORD = "Spm4Demo!26"

passed = 0
failed = 0


class Session:
    """一次浏览器会话：独立 CookieJar，方法默认带 X-SPM: 1。"""

    def __init__(self, name):
        self.name = name
        self.jar = http.cookiejar.CookieJar()
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.jar))

    def call(self, path, method="GET", body=None, header=True):
        url = API + path
        data = None
        headers = {}
        if header:
            headers["X-SPM"] = "1"
        if body is not None:
            data = json.dumps(body, ensure_ascii=False).encode("utf-8")
            headers["Content-Type"] = "application/json"
        request = urllib.request.Request(url, data=data, headers=headers, method=method)
        try:
            with self.opener.open(request, timeout=30) as response:
                return response.status, read_json(response)
        except urllib.error.HTTPError as error:
            return error.code, read_json(error)

    def raw(self, path, method="GET", body=None, header=True):
        """同 call，但保留原始状态码与 JSON，便于断言 403/413 等。"""
        return self.call(path, method, body, header)


def read_json(response):
    raw = response.read().decode("utf-8", "replace")
    try:
        return json.loads(raw) if raw else {}
    except json.JSONDecodeError:
        return {"raw": raw}


def check(name, condition, detail=""):
    global passed, failed
    if condition:
        passed += 1
        print("PASS " + name)
    else:
        failed += 1
        print("FAIL " + name + (" | " + detail if detail else ""))


def code_of(payload):
    return payload.get("code")


def main():
    suffix = str(int(time.time()))[-7:]
    student_name = "bcheck" + suffix
    upper_name = "bup" + suffix
    password = "Spm4Check!26"
    new_password = "Spm4Check!27"

    anon = Session("anon")
    alice = Session("alice")
    teacher = Session("teacher")
    temp = Session("temp")
    temp2 = Session("temp2")

    # 0 健康检查（A 提供，确认服务与上下文可用）
    status, payload = anon.raw("health")
    check("health 200 且 code=0", status == 200 and code_of(payload) == 0, f"{status} {payload}")

    # 1 未登录身份
    status, payload = anon.call("account/me")
    check("未登录 me 返回 401/40101", status == 401 and code_of(payload) == 40101, f"{status} {payload}")

    # 2 注册
    status, payload = anon.call("account/register", "POST",
                                {"username": student_name, "password": password, "displayName": "自检学生"})
    temp_id = payload.get("data", {}).get("id") if isinstance(payload.get("data"), dict) else None
    check("注册学生 200 且返回 id", status == 200 and code_of(payload) == 0 and isinstance(temp_id, int) and temp_id > 0,
          f"{status} {payload}")

    # 3 重复注册
    status, payload = anon.call("account/register", "POST",
                                {"username": student_name, "password": password, "displayName": "自检学生"})
    check("重复用户名注册 409/40901", status == 409 and code_of(payload) == 40901, f"{status} {payload}")

    # 4 越权字段与非法输入
    status, payload = anon.call("account/register", "POST",
                                {"username": "bsec" + suffix, "password": password,
                                 "displayName": "越权", "role": "TEACHER"})
    check("注册注入 role 400/40001", status == 400 and code_of(payload) == 40001, f"{status} {payload}")

    status, payload = anon.call("account/register", "POST",
                                {"username": "bshort" + suffix, "password": "1234567", "displayName": "短口令"})
    check("7 位口令注册 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")

    status, payload = anon.call("account/register", "POST",
                                {"username": "bad name" + suffix, "password": password, "displayName": "非法名"})
    check("含空格用户名注册 400", status == 400, f"{status} {payload}")

    # 5 用户名规范化：大写与空白应被接受并统一为小写
    status, payload = anon.call("account/register", "POST",
                                {"username": "  " + upper_name.upper() + "  ", "password": password,
                                 "displayName": "大写测试"})
    check("大写+空白用户名按规范化注册 200", status == 200 and code_of(payload) == 0, f"{status} {payload}")
    status, payload = anon.call("account/login", "POST", {"username": upper_name, "password": password})
    check("小写用户名可登录（验证规范化落库）", status == 200 and code_of(payload) == 0, f"{status} {payload}")

    # 5.1 注销该大写测试账号：避免演示库残留 ACTIVE 噪音账号（CLOSED 不再出现在 students/people）
    status, payload = anon.call("account/me?password=" + urllib.parse.quote(password), "DELETE")
    check("大写测试账号注销 200（清理演示库）", status == 200 and (payload.get("data") or {}).get("ok") is True,
          f"{status} {payload}")

    # 6 登录负例
    status, payload = anon.call("account/login", "POST", {"username": "alice", "password": "wrong-password"})
    check("alice 错误密码 401/40101", status == 401 and code_of(payload) == 40101, f"{status} {payload}")

    status, payload = anon.call("account/login", "POST", {"username": "locked", "password": DEMO_PASSWORD})
    check("locked 正确口令仍 401（禁用不可登录）", status == 401 and code_of(payload) == 40101, f"{status} {payload}")

    status, payload = anon.call("account/login", "POST", {"username": "who" + suffix, "password": DEMO_PASSWORD})
    check("不存在用户 401", status == 401 and code_of(payload) == 40101, f"{status} {payload}")

    # 7 登录正例与 me
    status, payload = alice.call("account/login", "POST", {"username": "alice", "password": DEMO_PASSWORD})
    data = payload.get("data") or {}
    check("alice 登录 200 且字段齐全",
          status == 200 and data.get("username") == "alice" and data.get("role") == "STUDENT" and data.get("id") == 2,
          f"{status} {payload}")
    status, payload = alice.call("account/me")
    check("alice me 与登录一致", status == 200 and (payload.get("data") or {}).get("id") == 2, f"{status} {payload}")

    # 8 请求头与角色越权
    status, payload = alice.raw("account/profile", "PUT", {"displayName": "越权改"}, header=False)
    check("写请求缺 X-SPM 头 403/40301", status == 403 and code_of(payload) == 40301, f"{status} {payload}")

    status, payload = alice.call("account/students")
    check("学生查学生列表 403", status == 403 and code_of(payload) == 40301, f"{status} {payload}")

    status, payload = alice.call("account/status", "PUT", {"studentId": 2, "state": "DISABLED"})
    check("学生启停学生 403", status == 403 and code_of(payload) == 40301, f"{status} {payload}")

    status, payload = alice.call("account/profile", "PUT", {"displayName": "x", "role": "TEACHER"})
    check("改资料夹带 role 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")

    # 9 临时学生：资料与密码
    status, payload = temp.call("account/login", "POST", {"username": student_name, "password": password})
    check("临时学生登录 200", status == 200 and code_of(payload) == 0, f"{status} {payload}")

    status, payload = temp.call("account/profile", "PUT", {"displayName": "自检学生改"})
    data = payload.get("data") or {}
    check("改资料 200 且回显新昵称", status == 200 and data.get("displayName") == "自检学生改", f"{status} {payload}")
    status, payload = temp.call("account/me")
    check("me 反映新昵称", (payload.get("data") or {}).get("displayName") == "自检学生改", f"{status} {payload}")

    status, payload = temp.call("account/password", "PUT", {"password": "not-my-password", "newPassword": new_password})
    check("旧密码错误 403 且不改密", status == 403, f"{status} {payload}")
    status, payload = temp2.call("account/login", "POST", {"username": student_name, "password": password})
    check("改密失败后原密码仍可登录", status == 200, f"{status} {payload}")

    status, payload = temp2.call("account/password", "PUT", {"password": password, "newPassword": new_password})
    check("改密成功 200/ok", status == 200 and (payload.get("data") or {}).get("ok") is True, f"{status} {payload}")
    status, payload = temp2.call("account/me")
    check("改密后旧会话失效 401", status == 401 and code_of(payload) == 40101, f"{status} {payload}")
    status, payload = temp.call("account/login", "POST", {"username": student_name, "password": password})
    check("改密后旧密码登录 401", status == 401, f"{status} {payload}")

    status, payload = temp.call("account/login", "POST", {"username": student_name, "password": new_password})
    check("改密后新密码登录 200", status == 200 and code_of(payload) == 0, f"{status} {payload}")

    # 10 people：可查他人摘要、不含自己、不含 username、keyword 生效
    status, payload = temp.call("account/people?keyword=alice&page=1&size=10")
    items = (payload.get("data") or {}).get("items") or []
    check("people 关键字命中 alice", status == 200 and any(i.get("id") == 2 for i in items), f"{status} {payload}")
    check("people 不含 username 字段", all("username" not in i for i in items), str(items))
    status, payload = temp.call("account/people?page=1&size=50")
    items = (payload.get("data") or {}).get("items") or []
    check("people 不返回自己", all(i.get("id") != temp_id for i in items), str(items))
    status, payload = temp.call("account/people?size=51")
    check("size 超 50 返回 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")

    # 11 教师：学生列表与启停
    status, payload = teacher.call("account/login", "POST", {"username": "teacher", "password": DEMO_PASSWORD})
    check("teacher 登录 200 且 role=TEACHER", status == 200 and (payload.get("data") or {}).get("role") == "TEACHER",
          f"{status} {payload}")

    found = None
    for page in range(1, 6):
        status, payload = teacher.call(f"account/students?page={page}&size=50")
        if status != 200:
            break
        items = (payload.get("data") or {}).get("items") or []
        for item in items:
            if item.get("username") == student_name:
                found = item
        if len(items) < 50:
            break
    check("学生列表含临时学生且 ACTIVE", found is not None and found.get("state") == "ACTIVE", str(found))

    status, payload = teacher.call("account/students?page=0")
    check("page=0 返回 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")

    status, payload = teacher.call("account/status", "PUT", {"studentId": temp_id, "state": "DISABLED"})
    check("教师停用学生 200", status == 200, f"{status} {payload}")
    status, payload = temp.call("account/login", "POST", {"username": student_name, "password": new_password})
    check("停用后登录 401", status == 401 and code_of(payload) == 40101, f"{status} {payload}")

    status, payload = teacher.call("account/status", "PUT", {"studentId": temp_id, "state": "CLOSED"})
    check("非法状态 CLOSED 返回 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")

    status, payload = teacher.call("account/status", "PUT", {"studentId": temp_id, "state": "ACTIVE"})
    check("教师启用学生 200", status == 200, f"{status} {payload}")

    # 12 退出与注销
    status, payload = temp.call("account/login", "POST", {"username": student_name, "password": new_password})
    check("启用后重新登录 200", status == 200, f"{status} {payload}")
    status, payload = temp.call("account/logout", "POST", {})
    check("退出 200", status == 200 and (payload.get("data") or {}).get("ok") is True, f"{status} {payload}")
    status, payload = temp.call("account/me")
    check("退出后 me 401", status == 401 and code_of(payload) == 40101, f"{status} {payload}")

    status, payload = temp.call("account/login", "POST", {"username": student_name, "password": new_password})
    status, payload = temp.call("account/me?password=" + urllib.parse.quote("wrong"), "DELETE")
    check("注销密码错误 403", status == 403, f"{status} {payload}")

    status, payload = temp.call("account/me?password=" + urllib.parse.quote(new_password), "DELETE")
    check("注销 200/ok", status == 200 and (payload.get("data") or {}).get("ok") is True, f"{status} {payload}")
    status, payload = temp.call("account/me")
    check("注销后会话失效 401", status == 401, f"{status} {payload}")
    status, payload = anon.call("account/login", "POST", {"username": student_name, "password": new_password})
    check("注销后不可登录 401", status == 401 and code_of(payload) == 40101, f"{status} {payload}")
    status, payload = anon.call("account/register", "POST",
                                {"username": student_name, "password": new_password, "displayName": "复用"})
    check("注销后用户名不可复用 409", status == 409 and code_of(payload) == 40901, f"{status} {payload}")

    # 13 动词不符
    status, payload = anon.call("account/register", "GET")
    check("register 用 GET 返回 405/40501", status == 405 and code_of(payload) == 40501, f"{status} {payload}")
    status, payload = alice.call("account/unknown")
    check("未知子路径 404", status == 404 and code_of(payload) == 40401, f"{status} {payload}")

    # 14 参数校验整改回归（A 第一轮验收整改）
    status, payload = alice.call("account/login", "POST", {"username": "alice", "password": DEMO_PASSWORD})
    check("整改段：alice 登录准备 200", status == 200, f"{status} {payload}")
    status, payload = teacher.call("account/login", "POST", {"username": "teacher", "password": DEMO_PASSWORD})
    check("整改段：teacher 登录准备 200", status == 200, f"{status} {payload}")

    status, payload = alice.call("account/me?extra=1")
    check("me 未定义 query 参数 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")
    status, payload = alice.call("account/people?extra=1")
    check("people 未定义 query 参数 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")
    status, payload = teacher.call("account/students?extra=1")
    check("students 未定义 query 参数 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")
    status, payload = alice.call("account/me?password=abc")
    check("me GET 带 password 400（password 仅 DELETE 允许）", status == 400, f"{status} {payload}")
    status, payload = anon.call("account/login?x=1", "POST", {"username": "alice", "password": DEMO_PASSWORD})
    check("login 带未定义 query 参数 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")

    status, payload = alice.call("account/people?page=")
    check("page 显式空值 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")
    status, payload = alice.call("account/people?size=")
    check("size 显式空值 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")
    status, payload = alice.call("account/people?page=%20")
    check("page 仅空白 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")
    status, payload = alice.call("account/people?page=0")
    check("page=0 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")
    status, payload = alice.call("account/people?size=51")
    check("size=51 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")
    status, payload = alice.call("account/people?size=abc")
    check("size 非数字 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")
    status, payload = teacher.call("account/students?page=")
    check("students page 显式空值 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")
    status, payload = alice.call("account/people")
    data = payload.get("data") or {}
    check("分页缺省仍取默认 1/10", status == 200 and data.get("page") == 1 and data.get("size") == 10,
          f"{status} {payload}")

    status, payload = teacher.call("account/status", "PUT", {"studentId": 0, "state": "DISABLED"})
    check("studentId=0 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")
    status, payload = teacher.call("account/status", "PUT", {"studentId": -1, "state": "DISABLED"})
    check("studentId 负数 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")
    status, payload = teacher.call("account/status", "PUT", {"studentId": 9007199254740992, "state": "DISABLED"})
    check("studentId 超 2^53-1 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")
    status, payload = teacher.call("account/status", "PUT", {"studentId": 9007199254740991, "state": "DISABLED"})
    check("studentId=2^53-1 放行后按不存在返回 404", status == 404 and code_of(payload) == 40401,
          f"{status} {payload}")
    status, payload = teacher.call("account/status", "PUT", {"studentId": "2", "state": "DISABLED"})
    check("studentId 字符串 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")
    status, payload = teacher.call("account/status", "PUT", {"studentId": 2.5, "state": "DISABLED"})
    check("studentId 小数 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")

    status, payload = alice.call("account/logout", "POST", {"extra": 1})
    check("logout 未知字段 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")
    status, payload = alice.call("account/me")
    check("logout 参数错误后会话仍有效 200", status == 200, f"{status} {payload}")
    status, payload = alice.call("account/logout", "POST", [1, 2])
    check("logout 数组体 400", status == 400 and code_of(payload) == 40001, f"{status} {payload}")
    status, payload = alice.call("account/me")
    check("logout 非法体后会话仍有效 200", status == 200, f"{status} {payload}")
    status, payload = alice.call("account/logout", "POST", {})
    check("logout 空对象 200", status == 200 and (payload.get("data") or {}).get("ok") is True,
          f"{status} {payload}")
    status, payload = alice.call("account/me")
    check("logout 成功后 me 401", status == 401 and code_of(payload) == 40101, f"{status} {payload}")
    status, payload = alice.call("account/login", "POST", {"username": "alice", "password": DEMO_PASSWORD})
    status, payload = alice.call("account/logout", "POST")
    check("logout 无请求体 200", status == 200 and (payload.get("data") or {}).get("ok") is True,
          f"{status} {payload}")
    status, payload = alice.call("account/me")
    check("无体退出后 me 401", status == 401 and code_of(payload) == 40101, f"{status} {payload}")

    print()
    print(f"通过 {passed}，失败 {failed}")
    if failed:
        print("结论：存在失败用例，不得视为通过。")
        return 1
    print("结论：全部用例通过（服务需为 clean verify 产物，数据库为演示库）。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
