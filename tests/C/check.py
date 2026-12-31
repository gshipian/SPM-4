#!/usr/bin/env python3
"""SPM-4 C 课程资源管理 HTTP 验收脚本（仅 Python 标准库，各用户独立 CookieJar）。

用法：
  py tests/C/check.py                      # 默认打本机 local-dev 部署 /spm4-dev/，用 local-session 登录
  py tests/C/check.py --base http://127.0.0.1:8080/spm4-dev/
  py tests/C/check.py --live               # 打正式 /spm4/，走 B 的 account/login（需 B 已交付）
"""
import argparse
import contextlib
import http.cookiejar
import io
import json
import sys
import urllib.error
import urllib.request
import uuid
import zipfile

LOCAL_BASE = 'http://127.0.0.1:8080/spm4-dev/'
LIVE_BASE = 'http://127.0.0.1:8080/spm4/'
DEMO_PASSWORD = 'Spm4Demo!26'

passed = 0
failed = 0


@contextlib.contextmanager
def case(name):
    global passed, failed
    try:
        yield
    except Exception as e:  # noqa: BLE001
        failed += 1
        print(f'FAIL {name}: {type(e).__name__}: {e}')
    else:
        passed += 1
        print(f'PASS {name}')


class Client:
    def __init__(self, base):
        self.base = base if base.endswith('/') else base + '/'
        self.jar = http.cookiejar.CookieJar()
        self.opener = urllib.request.build_opener(
            urllib.request.ProxyHandler({}),
            urllib.request.HTTPCookieProcessor(self.jar))

    def request(self, method, path, data=None, headers=None):
        req = urllib.request.Request(self.base + path, data=data, method=method, headers=headers or {})
        try:
            with self.opener.open(req, timeout=30) as r:
                return r.status, dict(r.headers), r.read()
        except urllib.error.HTTPError as e:
            return e.code, dict(e.headers), e.read()


def expect(status, raw, want_status, want_code=None):
    assert status == want_status, f'HTTP {status} != {want_status} body={raw[:200]!r}'
    v = json.loads(raw.decode('utf-8'))
    code = 0 if want_status == 200 else want_status * 100 + 1
    if want_code is not None:
        code = want_code
    assert v['code'] == code, f"code {v['code']} != {code} message={v.get('message')}"
    if code != 0:
        assert v.get('data') is None, f'失败响应 data 应为 null: {v}'
    return v['data']


def api(client, method, path, want_status=200, data=None, headers=None):
    if not path.startswith('api/'):
        path = 'api/v1/' + path
    body = None
    hdrs = dict(headers or {})
    if data is not None:
        body = json.dumps(data).encode('utf-8')
        hdrs.setdefault('Content-Type', 'application/json')
    if method != 'GET':
        hdrs.setdefault('X-SPM', '1')
    status, _, raw = client.request(method, path, body, hdrs)
    return expect(status, raw, want_status)


def multipart(fields, files=None):
    boundary = '----spm4check' + uuid.uuid4().hex
    parts = []
    for k, v in fields:
        parts.append(
            f'--{boundary}\r\nContent-Disposition: form-data; name="{k}"\r\n\r\n'.encode('utf-8')
            + v.encode('utf-8') + b'\r\n')
    for k, filename, ctype, content in files or []:
        head = (f'--{boundary}\r\nContent-Disposition: form-data; name="{k}"; filename="{filename}"\r\n'
                f'Content-Type: {ctype}\r\n\r\n')
        parts.append(head.encode('utf-8') + content + b'\r\n')
    parts.append(f'--{boundary}--\r\n'.encode('utf-8'))
    return b''.join(parts), f'multipart/form-data; boundary={boundary}'


def send_form(client, method, path, fields, files=None, want_status=200, query=''):
    body, ct = multipart(fields, files)
    headers = {'Content-Type': ct, 'X-SPM': '1'}
    status, _, raw = client.request(method, 'api/v1/resource/' + path + query, body, headers)
    return expect(status, raw, want_status)


def mp4(size, fill=7):
    b = bytearray([fill]) * size
    b[0:12] = b'\x00\x00\x00\x18ftypisom'
    return bytes(b)


def pdf(size):
    head = b'%PDF-1.7\n'
    return head + b'x' * (size - len(head))


def ooxml(docx=True):
    bos = io.BytesIO()
    with zipfile.ZipFile(bos, 'w', zipfile.ZIP_DEFLATED) as z:
        z.writestr('[Content_Types].xml', '<Types/>')
        z.writestr('word/document.xml' if docx else 'ppt/presentation.xml', '<doc/>')
    return bos.getvalue()


def upload(client, fields, file_tuple=None, want_status=200):
    return send_form(client, 'POST', 'upload', fields, [file_tuple] if file_tuple else [], want_status)


def edit(client, fields, file_tuple=None, want_status=200):
    return send_form(client, 'PUT', 'edit', fields, [file_tuple] if file_tuple else [], want_status)


def local_login(base, uid):
    c = Client(base)
    status, _, _ = c.request('POST', f'local-session?id={uid}', b'', {'X-SPM': '1'})
    assert status == 204, f'local-session 登录失败 uid={uid} status={status}'
    return c


def live_login(base, username):
    c = Client(base)
    status, _, raw = c.request('POST', 'api/v1/account/login',
                               json.dumps({'username': username, 'password': DEMO_PASSWORD}).encode('utf-8'),
                               {'Content-Type': 'application/json', 'X-SPM': '1'})
    assert status == 200, f'登录失败 {username}: {status} {raw[:120]!r}'
    return c


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--base', default=None)
    parser.add_argument('--live', action='store_true', help='打正式 /spm4/，走 account/login')
    args = parser.parse_args()
    base = args.base or (LIVE_BASE if args.live else LOCAL_BASE)
    print('目标：', base, '（live 登录）' if args.live else '（local-session 登录）')

    anon = Client(base)
    teacher = live_login(base, 'teacher') if args.live else local_login(base, 1)
    alice = live_login(base, 'alice') if args.live else local_login(base, 2)
    bob = live_login(base, 'bob') if args.live else local_login(base, 3)

    ctx = {}

    # ---------- 鉴权与基线 ----------
    with case('未登录 GET resource/list -> 401'):
        status, _, raw = anon.request('GET', 'api/v1/resource/list')
        expect(status, raw, 401)

    with case('未登录 POST resource/upload(带X-SPM) -> 401'):
        body, ct = multipart([('title', 't'), ('category', 'c'), ('downloadable', 'true')],
                             [('file', 'a.mp4', 'video/mp4', mp4(64))])
        status, _, raw = anon.request('POST', 'api/v1/resource/upload', body, {'Content-Type': ct, 'X-SPM': '1'})
        expect(status, raw, 401)

    with case('教师 POST 无 X-SPM 头 -> 403'):
        body, ct = multipart([('title', 't'), ('category', 'c'), ('downloadable', 'true')],
                             [('file', 'a.mp4', 'video/mp4', mp4(64))])
        status, _, raw = teacher.request('POST', 'api/v1/resource/upload', body, {'Content-Type': ct})
        expect(status, raw, 403)

    # ---------- 上传与详情/列表 ----------
    with case('教师上传 MP4 成功（title/category 去空白）'):
        data = upload(teacher, [('title', '  进度练习  '), ('category', ' 进度 '), ('downloadable', 'true')],
                      ('file', 'lesson.mp4', 'video/mp4', ctx.setdefault('mp4', mp4(86000))))
        assert isinstance(data, dict) and set(data) == {'id'} and isinstance(data['id'], int) and data['id'] > 0
        ctx['id'] = data['id']

    rid = ctx.get('id')

    with case('详情字段与契约一致'):
        d = api(alice, 'GET', f'resource/item?id={rid}')
        assert d == {'id': rid, 'title': '进度练习', 'category': '进度', 'kind': 'VIDEO',
                     'originalName': 'lesson.mp4', 'bytes': 86000, 'downloadable': True, 'ownerId': 1}, d

    with case('列表默认按 id 倒序且包含新资源'):
        d = api(alice, 'GET', 'resource/list')
        assert set(d) == {'items', 'page', 'size', 'total'}
        assert d['page'] == 1 and d['size'] == 10 and d['total'] >= 1
        ids = [x['id'] for x in d['items']]
        assert ids == sorted(ids, reverse=True), ids
        assert rid in ids, ids
        item = [x for x in d['items'] if x['id'] == rid][0]
        assert item == {'id': rid, 'title': '进度练习', 'category': '进度', 'kind': 'VIDEO',
                        'originalName': 'lesson.mp4', 'bytes': 86000, 'downloadable': True, 'ownerId': 1}, item

    with case('分类精确匹配'):
        d = api(alice, 'GET', 'resource/list?category=' + urllib.request.quote('进度'))
        assert any(x['id'] == rid for x in d['items']) and d['total'] >= 1
        d = api(alice, 'GET', 'resource/list?category=' + urllib.request.quote('不存在的分类zzz'))
        assert d['items'] == [] and d['total'] == 0, d

    with case('关键字匹配名称，条件取交集'):
        d = api(alice, 'GET', 'resource/list?keyword=' + urllib.request.quote('练习'))
        assert any(x['id'] == rid for x in d['items']), d
        d = api(alice, 'GET', 'resource/list?keyword=' + urllib.request.quote('无此关键字zzz'))
        assert d['items'] == [] and d['total'] == 0, d
        d = api(alice, 'GET', 'resource/list?category=' + urllib.request.quote('资料')
                + '&keyword=' + urllib.request.quote('练习'))
        assert d['items'] == [] and d['total'] == 0, d
        d = api(alice, 'GET', 'resource/list?category=' + urllib.request.quote('进度')
                + '&keyword=' + urllib.request.quote('练习'))
        assert any(x['id'] == rid for x in d['items']), d

    with case('LIKE 通配符被转义'):
        d = api(alice, 'GET', 'resource/list?keyword=' + urllib.request.quote('%'))
        assert d['total'] == 0 and d['items'] == [], d
        d = api(alice, 'GET', 'resource/list?keyword=' + urllib.request.quote('_'))
        assert d['total'] == 0 and d['items'] == [], d

    with case('分页：size=1、超页返回空列表'):
        d = api(alice, 'GET', 'resource/list?page=1&size=1')
        assert len(d['items']) == 1 and d['size'] == 1 and d['page'] == 1, d
        d = api(alice, 'GET', 'resource/list?page=9999&size=10')
        assert d['items'] == [] and d['page'] == 9999, d

    with case('分页/文本参数非法值 -> 400'):
        for q in ['resource/list?size=51', 'resource/list?size=0', 'resource/list?page=0',
                  'resource/list?page=-1', 'resource/list?page=abc', 'resource/list?page=',
                  'resource/list?size=', 'resource/list?page=99999999999999999999',
                  'resource/list?keyword=', 'resource/list?category=',
                  'resource/list?keyword=' + urllib.request.quote('k' * 51),
                  'resource/list?category=' + urllib.request.quote('c' * 33),
                  'resource/list?extra=1', 'resource/list?keyword=' + urllib.request.quote('a') + '&unknown=1']:
            api(alice, 'GET', q, 400)

    with case('id 参数非法值 -> 400'):
        for q in ['resource/item', 'resource/item?id=', 'resource/item?id=0', 'resource/item?id=-1',
                  'resource/item?id=abc', 'resource/item?id=1.0', 'resource/item?id=9007199254740992',
                  'resource/item?id=99999999999999999999', 'resource/item?id=' + str(rid) + '&extra=1']:
            api(alice, 'GET', q, 400)

    with case('合法但不存在的 id -> 404'):
        api(alice, 'GET', 'resource/item?id=9007199254740991', 404)
        api(alice, 'GET', 'resource/play?id=9007199254740991', 404)
        api(alice, 'GET', 'resource/download?id=9007199254740991', 404)

    # ---------- 播放与 Range ----------
    with case('学生整段播放 200 video/mp4'):
        status, hdrs, raw = alice.request('GET', f'api/v1/resource/play?id={rid}')
        assert status == 200, status
        ct = {k.lower(): v for k, v in hdrs.items()}
        assert ct.get('content-type', '').startswith('video/mp4'), ct
        assert ct.get('accept-ranges') == 'bytes', ct
        assert raw == ctx['mp4'], f'len {len(raw)}'

    with case('Range bytes=0-99 -> 206 Content-Range 正确'):
        status, hdrs, raw = alice.request('GET', f'api/v1/resource/play?id={rid}', headers={'Range': 'bytes=0-99'})
        h = {k.lower(): v for k, v in hdrs.items()}
        assert status == 206, (status, raw[:100])
        assert h.get('content-range') == 'bytes 0-99/86000', h
        assert len(raw) == 100 and raw == ctx['mp4'][:100], (len(raw), raw[:16])

    with case('Range 开区间/后缀区间 -> 206'):
        status, hdrs, raw = alice.request('GET', f'api/v1/resource/play?id={rid}', headers={'Range': 'bytes=85900-'})
        h = {k.lower(): v for k, v in hdrs.items()}
        assert status == 206 and h.get('content-range') == 'bytes 85900-85999/86000' and len(raw) == 100
        assert raw == ctx['mp4'][85900:], 'tail mismatch'
        status, hdrs, raw = alice.request('GET', f'api/v1/resource/play?id={rid}', headers={'Range': 'bytes=-100'})
        h = {k.lower(): v for k, v in hdrs.items()}
        assert status == 206 and h.get('content-range') == 'bytes 85900-85999/86000' and raw == ctx['mp4'][-100:]

    with case('非法 Range -> 416 且无副作用'):
        for rng in ['bytes=86000-', 'bytes=0-1,4-5', 'bytes=abc', 'bytes=5-3', 'bytes=-0', 'bytes=-', 'items=0-1']:
            status, hdrs, raw = alice.request('GET', f'api/v1/resource/play?id={rid}', headers={'Range': rng})
            assert status == 416, (rng, status, raw[:100])
            v = json.loads(raw.decode('utf-8'))
            assert v['code'] == 41601 and v['data'] is None, (rng, v)
            h = {k.lower(): v for k, v in hdrs.items()}
            assert h.get('content-range') == 'bytes */86000', (rng, h)

    # ---------- 下载权限与编辑 ----------
    with case('可下载时学生下载 200 attachment'):
        status, hdrs, raw = alice.request('GET', f'api/v1/resource/download?id={rid}')
        h = {k.lower(): v for k, v in hdrs.items()}
        assert status == 200 and raw == ctx['mp4'], (status, len(raw))
        assert h.get('content-disposition', '').startswith('attachment'), h
        assert 'lesson.mp4' in h.get('content-disposition', ''), h
        assert h.get('content-type', '').startswith('video/mp4'), h

    with case('教师关闭下载后：学生下载403，教师可下，学生仍可播放'):
        r = edit(teacher, [('id', str(rid)), ('title', '进度练习改'), ('category', '进度'), ('downloadable', 'false')])
        assert r == {'ok': True}, r
        d = api(alice, 'GET', f'resource/item?id={rid}')
        assert d['title'] == '进度练习改' and d['downloadable'] is False and d['bytes'] == 86000, d
        assert d['originalName'] == 'lesson.mp4' and d['kind'] == 'VIDEO', d
        api(alice, 'GET', f'resource/download?id={rid}', 403)
        api(bob, 'GET', f'resource/download?id={rid}', 403)
        status, _, raw = teacher.request('GET', f'api/v1/resource/download?id={rid}')
        assert status == 200 and raw == ctx['mp4'], status
        status, _, raw = alice.request('GET', f'api/v1/resource/play?id={rid}')
        assert status == 200 and raw == ctx['mp4'], status

    with case('教师重新开放下载并恢复原信息'):
        edit(teacher, [('id', str(rid)), ('title', '进度练习'), ('category', '进度'), ('downloadable', 'true')])
        d = api(alice, 'GET', f'resource/item?id={rid}')
        assert d['title'] == '进度练习' and d['downloadable'] is True, d
        status, _, raw = alice.request('GET', f'api/v1/resource/download?id={rid}')
        assert status == 200 and raw == ctx['mp4'], status

    # ---------- 替换文件 ----------
    with case('教师替换文件（lesson2.mp4 90000 字节）'):
        ctx['mp4b'] = mp4(90000, fill=9)
        r = edit(teacher, [('id', str(rid)), ('title', '进度练习二'), ('category', '进度二'), ('downloadable', 'true')],
                 ('file', 'lesson2.mp4', 'video/mp4', ctx['mp4b']))
        assert r == {'ok': True}, r
        d = api(alice, 'GET', f'resource/item?id={rid}')
        assert d['title'] == '进度练习二' and d['category'] == '进度二', d
        assert d['originalName'] == 'lesson2.mp4' and d['bytes'] == 90000 and d['kind'] == 'VIDEO', d
        status, hdrs, raw = alice.request('GET', f'api/v1/resource/play?id={rid}', headers={'Range': 'bytes=0-99'})
        h = {k.lower(): v for k, v in hdrs.items()}
        assert status == 206 and h.get('content-range') == 'bytes 0-99/90000', (status, h)
        assert raw == ctx['mp4b'][:100], 'replaced content mismatch'
        status, _, raw = alice.request('GET', f'api/v1/resource/download?id={rid}')
        assert status == 200 and raw == ctx['mp4b'], status
        edit(teacher, [('id', str(rid)), ('title', '进度练习'), ('category', '进度'), ('downloadable', 'true')])
        edit(teacher, [('id', str(rid)), ('title', '进度练习'), ('category', '进度'), ('downloadable', 'true')],
             ('file', 'lesson.mp4', 'video/mp4', ctx['mp4']))
        d = api(alice, 'GET', f'resource/item?id={rid}')
        assert d['originalName'] == 'lesson.mp4' and d['bytes'] == 86000, d

    # ---------- 文档类型 ----------
    with case('上传 PDF/PPTX/DOCX -> kind DOC，下载 200，播放 415'):
        ctx['doc_ids'] = []
        for name, ctype, content in [
            ('讲义.pdf', 'application/pdf', pdf(500)),
            ('课件.pptx', 'application/vnd.openxmlformats-officedocument.presentationml.presentation', ooxml(False)),
            ('作业.docx', 'application/vnd.openxmlformats-officedocument.wordprocessingml.document', ooxml(True)),
        ]:
            data = upload(teacher, [('title', name), ('category', '资料'), ('downloadable', 'true')],
                          ('file', name, ctype, content))
            did = data['id']
            ctx['doc_ids'].append(did)
            d = api(alice, 'GET', f'resource/item?id={did}')
            assert d['kind'] == 'DOC' and d['originalName'] == name and d['bytes'] == len(content), d
            status, hdrs, raw = alice.request('GET', f'api/v1/resource/download?id={did}')
            h = {k.lower(): v for k, v in hdrs.items()}
            assert status == 200 and raw == content, (name, status)
            assert h.get('content-type', '').split(';')[0] == ctype, (name, h)
            assert h.get('content-disposition', '').startswith('attachment'), h
            api(alice, 'GET', f'resource/play?id={did}', 415)
            api(teacher, 'GET', f'resource/play?id={did}', 415)

    # ---------- 负例：上传与编辑 ----------
    with case('负例上传（伪装扩展名415/空文件400/超限413/非法扩展415/MIME不符415/路径字符400/超长400/缺字段400/未知字段400/非法布尔400/学生403）均无副作用'):
        before = api(alice, 'GET', 'resource/list?size=50')
        before_total = before['total']
        upload(teacher, [('title', '伪'), ('category', '进度'), ('downloadable', 'true')],
               ('file', 'fake.mp4', 'video/mp4', b'this is plain text, not a video'), 415)
        upload(teacher, [('title', '伪'), ('category', '进度'), ('downloadable', 'true')],
               ('file', 'fake.pdf', 'application/pdf', b'GIF89a not a pdf'), 415)
        upload(teacher, [('title', '伪'), ('category', '进度'), ('downloadable', 'true')],
               ('file', 'ppt.pdf', 'application/pdf', ooxml(False)), 415)
        upload(teacher, [('title', '伪'), ('category', '进度'), ('downloadable', 'true')],
               ('file', 'd.docx', 'application/vnd.openxmlformats-officedocument.wordprocessingml.document', ooxml(False)), 415)
        upload(teacher, [('title', '空'), ('category', '进度'), ('downloadable', 'true')],
               ('file', 'empty.mp4', 'video/mp4', b''), 400)
        upload(teacher, [('title', '超限'), ('category', '进度'), ('downloadable', 'true')],
               ('file', 'big.pdf', 'application/pdf', pdf(20 * 1024 * 1024 + 1)), 413)
        upload(teacher, [('title', '扩展名'), ('category', '进度'), ('downloadable', 'true')],
               ('file', 'run.exe', 'application/octet-stream', mp4(64)), 415)
        upload(teacher, [('title', 'MIME'), ('category', '进度'), ('downloadable', 'true')],
               ('file', 'a.pdf', 'video/mp4', pdf(64)), 415)
        upload(teacher, [('title', 'MIME'), ('category', '进度'), ('downloadable', 'true')],
               ('file', 'a.mp4', 'application/octet-stream', mp4(64)), 415)
        upload(teacher, [('title', '路径'), ('category', '进度'), ('downloadable', 'true')],
               ('file', '../evil.mp4', 'video/mp4', mp4(64)), 400)
        upload(teacher, [('title', '路径'), ('category', '进度'), ('downloadable', 'true')],
               ('file', 'a/b.mp4', 'video/mp4', mp4(64)), 400)
        upload(teacher, [('title', 't' * 101), ('category', '进度'), ('downloadable', 'true')],
               ('file', 'a.mp4', 'video/mp4', mp4(64)), 400)
        upload(teacher, [('title', '   '), ('category', '进度'), ('downloadable', 'true')],
               ('file', 'a.mp4', 'video/mp4', mp4(64)), 400)
        upload(teacher, [('title', 't'), ('category', 'c' * 33), ('downloadable', 'true')],
               ('file', 'a.mp4', 'video/mp4', mp4(64)), 400)
        upload(teacher, [('title', 't'), ('category', '进度')],
               ('file', 'a.mp4', 'video/mp4', mp4(64)), 400)
        upload(teacher, [('title', 't'), ('category', '进度'), ('downloadable', '1')],
               ('file', 'a.mp4', 'video/mp4', mp4(64)), 400)
        upload(teacher, [('title', 't'), ('category', '进度'), ('downloadable', 'true'), ('extra', '1')],
               ('file', 'a.mp4', 'video/mp4', mp4(64)), 400)
        upload(teacher, [('title', 'a'), ('title', 'b'), ('category', '进度'), ('downloadable', 'true')],
               ('file', 'a.mp4', 'video/mp4', mp4(64)), 400)
        upload(teacher, [('title', 't'), ('category', '进度'), ('downloadable', 'true')], None, 400)
        send_form(teacher, 'POST', 'upload', [('title', 't'), ('category', '进度'), ('downloadable', 'true')],
                  [('other', 'a.mp4', 'video/mp4', mp4(64))], 400)
        upload(alice, [('title', 't'), ('category', '进度'), ('downloadable', 'true')],
               ('file', 'a.mp4', 'video/mp4', mp4(64)), 403)
        after = api(alice, 'GET', 'resource/list?size=50')
        assert after['total'] == before_total, (before_total, after['total'])

    with case('非 multipart 请求/带 query 的写请求 -> 400'):
        status, _, raw = teacher.request('POST', 'api/v1/resource/upload',
                                         json.dumps({'title': 't'}).encode('utf-8'),
                                         {'Content-Type': 'application/json', 'X-SPM': '1'})
        expect(status, raw, 400)
        send_form(teacher, 'POST', 'upload', [('title', 't'), ('category', 'c'), ('downloadable', 'true')],
                  [('file', 'a.mp4', 'video/mp4', mp4(64))], 400, query='?x=1')

    with case('编辑负例：不存在404/非法文件415且原资源不变/学生403'):
        edit(teacher, [('id', '9007199254740991'), ('title', 't'), ('category', 'c'), ('downloadable', 'true')], None, 404)
        edit(teacher, [('id', str(rid)), ('title', '不应生效'), ('category', '改'), ('downloadable', 'false')],
             ('file', 'bad.mp4', 'video/mp4', b'broken content'), 415)
        d = api(alice, 'GET', f'resource/item?id={rid}')
        assert d['title'] == '进度练习' and d['category'] == '进度' and d['downloadable'] is True, d
        assert d['originalName'] == 'lesson.mp4' and d['bytes'] == 86000, d
        edit(alice, [('id', str(rid)), ('title', '学生改'), ('category', '进度'), ('downloadable', 'true')], None, 403)
        edit(teacher, [('id', 'abc'), ('title', 't'), ('category', 'c'), ('downloadable', 'true')], None, 400)
        edit(teacher, [('id', '0'), ('title', 't'), ('category', 'c'), ('downloadable', 'true')], None, 400)
        edit(teacher, [('id', '9007199254740992'), ('title', 't'), ('category', 'c'), ('downloadable', 'true')], None, 400)
        edit(teacher, [('id', str(rid)), ('title', 't'), ('category', 'c'), ('downloadable', 'yes')], None, 400)
        edit(teacher, [('id', str(rid)), ('title', 't'), ('category', 'c'), ('downloadable', 'true'), ('extra', 'x')], None, 400)
        edit(teacher, [('id', str(rid)), ('title', 't'), ('downloadable', 'true')], None, 400)

    # ---------- 删除 ----------
    with case('删除负例：学生403/不存在404/缺参400/未知参数400'):
        api(alice, 'DELETE', f'resource/item?id={rid}', 403)
        api(teacher, 'DELETE', 'resource/item?id=9007199254740991', 404)
        api(teacher, 'DELETE', 'resource/item', 400)
        api(teacher, 'DELETE', 'resource/item?id=abc', 400)
        api(teacher, 'DELETE', f'resource/item?id={rid}&extra=1', 400)

    with case('教师删除后：详情/播放/下载/再删/编辑均404，列表不可见'):
        r = api(teacher, 'DELETE', f'resource/item?id={rid}')
        assert r == {'ok': True}, r
        api(alice, 'GET', f'resource/item?id={rid}', 404)
        api(alice, 'GET', f'resource/play?id={rid}', 404)
        api(alice, 'GET', f'resource/download?id={rid}', 404)
        api(teacher, 'GET', f'resource/play?id={rid}', 404)
        api(teacher, 'DELETE', f'resource/item?id={rid}', 404)
        edit(teacher, [('id', str(rid)), ('title', 't'), ('category', 'c'), ('downloadable', 'true')], None, 404)
        d = api(alice, 'GET', 'resource/list?size=50')
        assert all(x['id'] != rid for x in d['items']), d

    with case('动词不符 405 / 未知路径 404'):
        api(alice, 'GET', 'resource/upload', 405)
        api(alice, 'POST', 'resource/list', 405)
        api(alice, 'POST', f'resource/item?id={rid}', 405)
        api(alice, 'GET', 'resource/play', 400)
        api(alice, 'GET', 'resource/nope', 404)

    # ---------- 清理本次创建的文档 ----------
    with case('清理测试文档'):
        for did in ctx.get('doc_ids', []):
            api(teacher, 'DELETE', f'resource/item?id={did}')
            api(alice, 'GET', f'resource/item?id={did}', 404)

    print(f'\nRESULT passed={passed} failed={failed}')
    return 1 if failed else 0


if __name__ == '__main__':
    sys.exit(main())
