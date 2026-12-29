from pathlib import Path
import subprocess,shutil,os,zipfile
p=Path('local-dev')
if p.exists():raise SystemExit('请先移走旧 local-dev')
p.mkdir()
with zipfile.ZipFile('target/spm4.war') as z:z.extractall(p)
subprocess.run(['javac','-encoding','UTF-8','--release','17','-cp',os.pathsep.join(['target/classes',str(Path(os.environ['CATALINA_HOME'])/'lib/*')]),'-d',str(p/'WEB-INF/classes'),'src/test/dev/LocalSession.java'],check=True)
print('只将 local-dev 内容复制至独立本机 Tomcat 的 webapps/spm4-dev。禁止提交或发布此目录。')
