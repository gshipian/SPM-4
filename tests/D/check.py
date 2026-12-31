"""仅对全新本地演示库执行一次。默认使用 B 登录，--local 使用独立 spm4-dev。"""
import argparse
import json
import os
import time
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone, timedelta
from http.cookiejar import CookieJar
from urllib.request import Request, build_opener, HTTPCookieProcessor, ProxyHandler
from urllib.error import HTTPError

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--local', action='store_true')
args = parser.parse_args()
root = 'http://127.0.0.1:8080/' + ('spm4-dev/' if args.local else 'spm4/')
base = root + 'api/v1/'

class Session:
    def __init__(self, uid=0):
        self.http = build_opener(ProxyHandler({}), HTTPCookieProcessor(CookieJar()))
        self.uid = uid
        if not uid:
            return
        if args.local:
            req = Request(root + 'local-session?id=' + str(uid), headers={'X-SPM':'1'}, method='POST')
            with self.http.open(req, timeout=10) as response:
                assert response.status == 204
        else:
            name = ['','teacher','alice','bob'][uid]
            self.call('account/login','POST',dict(username=name,password=os.environ['SPM_DEMO_PASSWORD']))
            assert self.call('account/me')['id'] == uid

    def call(self, path, method='GET', data=None, expected=200, mark=True):
        url = base + ('' if path.startswith('account/') else 'assessment/') + path
        headers = {'X-SPM':'1'} if mark else {}
        body = None
        if data is not None:
            headers['Content-Type'] = 'application/json'
            body = json.dumps(data, ensure_ascii=False).encode()
        try:
            response = self.http.open(Request(url,body,headers,method=method),timeout=12)
        except HTTPError as error:
            response = error
        with response:
            status = response.status
            result = json.load(response)
        print(self.uid, method, path, status, result['code'])
        assert status in (expected if isinstance(expected,tuple) else (expected,)), (path,status,result.get('message'))
        assert result['code'] == (0 if status == 200 else status*100+1)
        if status != 200:
            assert result['data'] is None
        if self.uid in (2,3):
            assert 'correctIndex' not in json.dumps(result)
        return result['data']

def due(seconds):
    return (datetime.now(timezone.utc)+timedelta(seconds=seconds)).strftime('%Y-%m-%dT%H:%M:%SZ')

if not __debug__:
    raise RuntimeError('请启用断言')
guest, teacher, alice, bob = [Session(i).call for i in range(4)]
plan = dict(title=' 作业 <&> ',description='中文测试',dueAt=due(3600),questions=[])
hw = dict(kind='HOMEWORK',**plan)
submit = dict(activityId=1,content=' 初稿 ',answers=[])
revise = dict(activityId=1,content='路径 A→B')
grade = dict(id=1,score=90,feedback='顺序正确')
for path,method,body,wrong,owner in [
    ('publish','POST',hw,alice,teacher), ('edit','PUT',dict(id=1,**plan),alice,teacher),
    ('submit','POST',submit,teacher,alice), ('revise','PUT',revise,teacher,alice),
    ('grade','PUT',grade,alice,teacher)]:
    guest(path,method,body,401)
    wrong(path,method,body,403)
    owner(path,method,{},400)
    owner(path,method,body,403,False)
    owner(path,method,dict(body,studentId=3),400)
for path in ['list','item?id=1','mine?activityId=1','submissions?activityId=1','stats?activityId=1']:
    guest(path,expected=401)
for path in ['list?size=51','list?page=0','item?id=1&id=2','item?id=9007199254740992','mine?activityId=1&studentId=2']:
    bob(path,expected=400)
alice('publish',expected=405)
alice('item?id=99999',expected=404)
alice('stats?activityId=1',expected=403)
alice('submissions?activityId=1',expected=403)
teacher('mine?activityId=1',expected=403)
assert alice('list?page=999')['items'] == []
assert alice('list?kind=QUIZ')['items'][0]['questions'][0]['id'] == 1
assert teacher('item?id=2')['questions'][0]['correctIndex'] == 1
assert teacher('stats?activityId=1') == dict(submitted=0,graded=0,average=None)
alice('submit','POST',dict(submit,activityId='1'),400)
alice('submit','POST',dict(submit,content='  '),400)
sid = alice('submit','POST',submit)['id']
alice('submit','POST',submit,409)
teacher('edit','PUT',dict(id=1,**plan),409)
bob('mine?activityId=1',expected=404)
bob('revise','PUT',revise,404)
assert alice('revise','PUT',revise) == {'ok':True}
alice('revise','PUT',revise)
row = teacher('submissions?activityId=1')['items'][0]
assert row['content'] == revise['content'] and row['score'] is None and row['feedback'] is None
assert teacher('stats?activityId=1')['average'] is None
grade['id'] = sid
for invalid in [True,90.5,'90',101]:
    teacher('grade','PUT',dict(grade,score=invalid),400)
teacher('grade','PUT',grade)
teacher('grade','PUT',grade)
mine = alice('mine?activityId=1')
assert mine['score'] == 90 and mine['feedback'] == grade['feedback'] and mine['studentId'] == 2
alice('revise','PUT',revise,409)
assert teacher('submissions?activityId=1&page=999')['items'] == []
assert teacher('stats?activityId=1') == dict(submitted=1,graded=1,average=90)
quiz = dict(activityId=2,content='',answers=[dict(questionId=1,index=1)])
alice('item?id=2')
alice('submit','POST',dict(quiz,answers=[]),400)
qid = alice('submit','POST',quiz)['id']
assert alice('mine?activityId=2')['score'] == 100
alice('submit','POST',quiz,409)
alice('revise','PUT',dict(revise,activityId=2),409)
teacher('grade','PUT',dict(grade,id=qid),409)
q = dict(prompt='哪一个？',options=['甲','乙'],correctIndex=0)
paper = dict(hw,kind='QUIZ',questions=[q])
teacher('publish','POST',dict(hw,dueAt=due(-1)),400)
teacher('publish','POST',dict(paper,questions=[dict(q,options=['甲',' 甲'])]),400)
key = teacher('publish','POST',paper)['id']
edit = dict(plan,id=key,questions=[q,q,q])
teacher('edit','PUT',edit)
data = bob('item?id='+str(key))
assert len(data['questions']) == 3 and data['title'] == hw['title'].strip()
answers = [dict(questionId=v['id'],index=int(i==2)) for i,v in enumerate(data['questions'])]
work = dict(activityId=key,content='',answers=answers)
bob('submit','POST',dict(work,answers=[answers[0]]*3),400)
bob2 = Session(3).call
with ThreadPoolExecutor(2) as pool:
    results = list(pool.map(lambda call:call('submit','POST',work,(200,409)),[bob,bob2]))
assert results.count(None) == 1
assert bob('mine?activityId='+str(key))['score'] == 67
assert teacher('stats?activityId='+str(key))['submitted'] == 1
late = teacher('publish','POST',dict(hw,dueAt=due(3)))['id']
time.sleep(4)
assert alice('item?id='+str(late))['state'] == 'CLOSED'
alice('submit','POST',dict(submit,activityId=late),409)
teacher('edit','PUT',dict(plan,id=late),409)
assert teacher('stats?activityId='+str(late))['submitted'] == 0
print('D01-D10 PASS')
