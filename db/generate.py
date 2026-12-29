from pathlib import Path
p=Path(__file__).parent
file=p/'init.sql'
head=file.read_text(encoding='utf8').split('CREATE TABLE')[0]
file.write_text(head+''.join(f.read_text(encoding='utf8') for f in sorted(p.glob('[1-8]0_*.sql'))),encoding='utf8')
