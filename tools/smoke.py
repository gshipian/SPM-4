from urllib.request import build_opener,HTTPCookieProcessor,ProxyHandler,Request
from urllib.error import HTTPError
import json,sys
base='http://127.0.0.1:8080/spm4/'
def call(client,path,status=200,data=None):
 req=Request(base+path,None if data==None else json.dumps(data).encode(),headers={'Content-Type':'application/json','X-SPM':'1'})
 try:r=client.open(req,timeout=8)
 except HTTPError as e:r=e
 raw=r.read()
 if r.code!=status:raise SystemExit((path,r.code,status,raw[:150]))
 print(r.code,path)
 if 'json' in r.headers.get('Content-Type',''):
  v=json.loads(raw)
  if v['code']!=(0 if status==200 else status*100+1):raise SystemExit(v)
  return v['data']
def client():return build_opener(ProxyHandler({}),HTTPCookieProcessor())
if __name__=='__main__':
 c=client();api='api/v1/'
 if call(c,api+'health')!={'status':'UP'}:raise SystemExit('健康失败')
 for mod in 'account resource assessment notice post community'.split():
  call(c,'pages/'+mod+'/index.html')
  call(c,api+mod+('/me' if mod=='account' else '/search' if mod=='post' else '/list'),401)
 if 'real' in sys.argv:
  for name,i in [('teacher',1),('alice',2),('bob',3)]:
   c=client();call(c,api+'account/login',200,dict(username=name,password='Spm4Demo!26'))
   if call(c,api+'account/me')['id']!=i:raise SystemExit('身份错位')
   for path in ['resource/list','assessment/list','notice/list','post/search','community/list']:
    if not isinstance(call(c,api+path)['items'],list):raise SystemExit(path)
   if i!=1:call(c,api+'notice/publish',403,dict(title='禁止',body='禁止',pinned=False))
   call(c,api+'account/logout',200,{});call(c,api+'account/me',401)
