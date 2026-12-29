"""在工程根运行。A 用自己可信基线的脚本和清单，不使用成员携带的检查器。"""
from pathlib import Path
import json,hashlib,sys,zipfile,os,tempfile,shutil,subprocess
root=Path(__file__).resolve().parents[1]
def check(ok,m):
 if not ok: raise SystemExit('拒绝：'+m)
def digest(data):return hashlib.sha256(data).hexdigest()
def inventory(p):
 result={}
 for f in p.rglob('*'):
  rel=f.relative_to(p)
  if rel.parts[0] in ('.git','target','.idea','.vscode','.env','local-dev','__pycache__') or rel.as_posix()=='tools/base.json':continue
  check(not f.is_symlink(),str(rel))
  if f.is_file():result[rel.as_posix()]=digest(f.read_bytes().replace(b'\r\n',b'\n') if f.suffix not in ('.png','.jpg','.mp4') else f.read_bytes())
 return result
def run():
 base=(root/'tools/base.json').read_bytes(); spec=json.loads(base);old=spec['hashes'];who=spec['owners'];key=digest(base)
 cmd,*args=sys.argv[1:];now=inventory(root)
 if cmd=='base':
  check(now==old,'基础版本不同 '+str([f for f in set(old)|set(now) if now.get(f)!=old.get(f)]));print(key);return
 if cmd=='release':
  war=root/'target/spm4.war'
  with zipfile.ZipFile(war) as z:
   for f in z.namelist():
    check(not any(i in f for i in ['Fixture','LocalSession','Mock','/test/']),f)
    if f.endswith(('.class','.html','.js')):check(not any(x in z.read(f) for x in [b'50101', '尚未实现'.encode(),'尚未交付'.encode(),b'UnsupportedOperationException']),f)
  print('WAR 静态门禁通过，仍需业务测试');return
 k=args[0];check(k in 'BCDEFG' and len(k)==1,'成员')
 if cmd=='pack':
  changed=sorted(f for f in set(old)|set(now) if old.get(f)!=now.get(f))
  check(changed,'没有改动')
  for f in changed:check(who.get(f)==k and f in now,'越界或删除 '+f)
  out=root.parent/(k+'-delta.zip')
  with zipfile.ZipFile(out,'x',zipfile.ZIP_DEFLATED) as z:
   z.writestr('manifest.json',json.dumps(dict(base=key,member=k,paths=changed)))
   for f in changed:z.write(root/f,f)
  print(out);return
 check(cmd=='merge','子命令')
 zpath=Path(args[1]);dest=Path(args[2]).resolve()
 check(not dest.exists() and not dest.is_relative_to(root),'目标必须为工程外新目录')
 with zipfile.ZipFile(zpath) as z:
  names=z.namelist();check(names.count('manifest.json')==1 and len(set(names))==len(names),'包内重名')
  check(sum(i.file_size for i in z.infolist())<16000000,'超过16MB')
  m=json.loads(z.read('manifest.json'));paths=m['paths']
  check(m['base']==key and m['member']==k and paths and sorted(names)==sorted(paths+['manifest.json']),'基线/成员/清单不符')
  for f in paths:
   check(who.get(f)==k and now.get(f)==old.get(f),'越界或已有改动 '+f)
  with tempfile.TemporaryDirectory(dir=dest.parent) as tmp:
   stage=Path(tmp)/'tree'
   for f in list(now)+['tools/base.json']:
    (stage/f).parent.mkdir(exist_ok=True,parents=True);shutil.copy2(root/f,stage/f)
   for f in paths:
    (stage/f).parent.mkdir(parents=True,exist_ok=True);(stage/f).write_bytes(z.read(f))
   check(not dest.exists(),'目标已存在');stage.rename(dest)
  print('新候选目录',dest,'变更',paths)
if __name__=='__main__':run()
