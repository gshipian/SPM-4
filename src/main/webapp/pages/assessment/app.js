import {api} from '../../js/core.js';

const view = document.querySelector('#view');
const message = document.querySelector('#message');
const kinds = {HOMEWORK:'作业', QUIZ:'测试'};
const request = (path, method, data) => api('assessment/' + path, method, data);
const time = iso => new Date(iso).toLocaleString('zh-CN', {hour12:false});
let teacher, filter = '', page = 1, busy = false;

function el(tag, text, cls) {
  const node = document.createElement(tag);
  if (text != null) node.textContent = text;
  if (cls) node.className = cls;
  return node;
}
function group(...children) {
  const box = el('div', null, 'tools');
  box.append(...children);
  return box;
}
function button(label, click, secondary = false) {
  const b = el('button', label, secondary ? 'secondary' : '');
  b.type = 'button';
  b.onclick = () => { if (!busy) click(); };
  return b;
}
function field(parent, label, type, value = '', max) {
  const wrap = el('label', label);
  const input = el(type === 'textarea' ? 'textarea' : 'input');
  if (type !== 'textarea') input.type = type;
  input.value = value;
  input.required = true;
  if (max) input.maxLength = max;
  wrap.append(input);
  parent.append(wrap);
  return input;
}
function choice(parent, title, values, value) {
  const label = el('label', title), select = el('select');
  for (const [id, name] of Object.entries(values)) select.add(new Option(name, id));
  select.value = value;
  label.append(select);
  parent.append(label);
  return select;
}
function notify(text, error = false) {
  message.className = error ? 'error' : '';
  message.textContent = text;
  if (error) message.scrollIntoView({block:'nearest'});
}
function failure(e) {
  notify(e.status === 401 ? '登录已失效，请重新登录' : e.message || '请求失败', true);
  if (e.status === 401) location.assign('../account/index.html');
}
async function load(render, success = '') {
  view.replaceChildren(el('p','正在加载…'));
  notify(success);
  try {
    const me = await api('account/me');
    teacher = me.role === 'TEACHER';
    document.querySelector('#identity').textContent = me.displayName + (teacher ? ' · 教师' : ' · 学生');
    const box = el('div');
    await render(box);
    view.replaceChildren(box);
    view.focus();
  } catch (e) {
    failure(e);
    view.replaceChildren(button('重新加载', () => load(render)), back());
  }
}
function save(form, label, action) {
  const send = el('button', label);
  send.type = 'submit';
  form.append(send);
  form.onsubmit = async event => {
    event.preventDefault();
    if (busy) return;
    busy = send.disabled = true;
    notify('正在保存…');
    try { await action(); }
    catch (e) { failure(e); }
    finally { busy = send.disabled = false; }
  };
}
function pager(data, go) {
  const last = Math.max(1, Math.ceil(data.total / data.size));
  const prev = button('上一页', () => go(data.page - 1), true);
  const next = button('下一页', () => go(data.page + 1), true);
  prev.disabled = data.page <= 1;
  next.disabled = data.page >= last;
  return group(prev, el('span',data.page + ' / ' + last + ' 页 · 共 ' + data.total + ' 条'), next);
}
function back() { return button('← 返回列表', () => load(list), true); }
function heading(box, a) {
  const open = a.state === 'OPEN';
  const row = group(el('span', kinds[a.kind] + ' · ' + (open ? '进行中' : '已截止'),
    open ? 'badge' : 'badge closed'), el('small','截止于 ' + time(a.dueAt)));
  box.append(row, el('h2',a.title), el('p',a.description,'copy'));
}
async function list(box) {
  const data = await request('list?page=' + page + (filter ? '&kind=' + filter : ''));
  const bar = group();
  for (const [id,label] of Object.entries({'':'全部',...kinds})) {
    const b = button(label, () => { filter = id; page = 1; load(list); }, filter !== id);
    b.setAttribute('aria-pressed', String(filter === id));
    bar.append(b);
  }
  if (teacher) bar.append(button('＋ 发布活动', () => editor()));
  box.append(bar);
  if (!data.items.length) box.append(el('p','暂无活动'));
  for (const a of data.items) {
    const card = el('article');
    heading(card,a);
    card.append(button(teacher ? '查看提交与统计' : '查看详情与成绩', () => detail(a.id)));
    box.append(card);
  }
  box.append(pager(data, n => { page = n; load(list); }));
}

function editor(a) {
  const form = el('form');
  view.replaceChildren(back(), el('h2',a ? '编辑活动' : '发布活动'), form);
  notify('');
  const kind = choice(form,'活动类型',kinds,a?.kind || 'HOMEWORK');
  kind.disabled = !!a;
  const title = field(form,'标题','text',a?.title,100);
  const desc = field(form,'要求','textarea',a?.description,5000);
  const due = field(form,'截止时间（本地时间）','datetime-local');
  due.step = 1;
  if (a) {
    const date = new Date(a.dueAt);
    due.value = new Date(date.getTime() - date.getTimezoneOffset()*60000).toISOString().slice(0,19);
  }
  const paper = el('fieldset'), questions = el('div');
  const drafts = new Map();
  function add(q) {
    if (drafts.size >= 20) return notify('最多 20 题',true);
    const card = el('article');
    const prompt = field(card,'题干','textarea',q?.prompt,500);
    const options = field(card,'选项（每行一项，共 2 至 6 项）','textarea',q?.options.join('\n'));
    const key = field(card,'正确选项序号（从 1 开始）','number',(q?.correctIndex ?? 0)+1);
    key.min = 1;
    key.max = 6;
    drafts.set(card, () => ({
      prompt:prompt.value, options:options.value.split('\n').map(v => v.trim()), correctIndex:Number(key.value)-1
    }));
    card.append(button('移除此题', () => {
      if (confirm('确定移除此题？')) { drafts.delete(card); card.remove(); }
    },true));
    questions.append(card);
  }
  paper.append(el('legend','单选题 · 1 至 20 题'), questions, button('添加题目', () => add(), true));
  a?.questions.forEach(add);
  kind.onchange = () => {
    paper.hidden = paper.disabled = kind.value !== 'QUIZ';
    if (!paper.hidden && !drafts.size) add();
  };
  kind.onchange();
  form.append(paper);
  save(form,a ? '保存修改' : '确认发布',async () => {
    const data = {title:title.value, description:desc.value, dueAt:new Date(due.value).toISOString().slice(0,19)+'Z',
      questions:kind.value === 'QUIZ' ? Array.from(drafts.values(), read => read()) : []};
    if (a) await request('edit','PUT',{...data,id:a.id});
    else await request('publish','POST',{...data,kind:kind.value});
    page = 1;
    filter = kind.value;
    await load(list,a ? '活动已更新' : '活动已发布');
  });
  title.focus();
}

function detail(id, n = 1, success = '') {
  return load(async box => {
    const a = await request('item?id=' + id);
    box.append(back());
    heading(box,a);
    if (teacher) await management(box,a,n);
    else await student(box,a);
  },success);
}
function showWork(box,a,s) {
  box.append(el('small','提交于 ' + time(s.submittedAt)),
    el('h3',s.score == null ? '待批改' : s.score + ' 分'));
  if (s.content) box.append(el('p',s.content,'copy'));
  if (s.feedback != null) box.append(el('p','教师反馈：' + s.feedback,'copy'));
  for (const [i,q] of a.questions.entries()) {
    const answer = s.answers.find(x => x.questionId === q.id);
    box.append(el('p',(i+1) + '. ' + q.prompt + '\n所选：' + q.options[answer.index],'copy'));
  }
}
async function management(box,a,n) {
  const suffix = '?activityId=' + a.id;
  const [stats,data] = await Promise.all([request('stats'+suffix),request('submissions'+suffix+'&page='+n)]);
  box.append(el('p','已提交 ' + stats.submitted + '　已评分 ' + stats.graded + '　平均分 ' +
    (stats.average == null ? '暂无' : stats.average.toFixed(2)),'stats'));
  if (!stats.submitted && a.state === 'OPEN') box.append(button('编辑活动', () => editor(a)));
  if (a.questions.length) {
    const paper = el('details');
    paper.append(el('summary','查看试卷与答案'));
    for (const q of a.questions) paper.append(el('p',q.prompt + '\n' +
      q.options.map((o,i) => (i === q.correctIndex ? '✓ ' : '· ') + o).join('\n'),'copy'));
    box.append(paper);
  }
  box.append(el('h2','提交记录'));
  if (!data.items.length) box.append(el('p','暂无提交'));
  for (const s of data.items) {
    const card = el('article');
    card.append(el('h3','学生 #' + s.studentId + ' · 提交 #' + s.id));
    showWork(card,a,s);
    if (a.kind === 'HOMEWORK') {
      const form = el('form');
      const score = field(form,'分数（0 至 100）','number',s.score ?? '');
      score.min = 0;
      score.max = 100;
      const feedback = field(form,'反馈','textarea',s.feedback ?? '',500);
      save(form,'保存批改',async () => {
        await request('grade','PUT',{id:s.id,score:Number(score.value),feedback:feedback.value});
        await detail(a.id,n,'批改已保存');
      });
      card.append(form);
    }
    box.append(card);
  }
  box.append(pager(data,p => detail(a.id,p)));
}
async function student(box,a) {
  let work;
  try { work = await request('mine?activityId=' + a.id); }
  catch (e) { if (e.status !== 404) throw e; }
  if (work) showWork(box,a,work);
  else box.append(el('p','尚未提交'));
  if (a.state !== 'OPEN' || (work && (work.score != null || a.kind === 'QUIZ'))) return;
  const form = el('form');
  box.append(form);
  if (a.kind === 'HOMEWORK') {
    const content = field(form,'作业正文（最多 5000 字）','textarea',work?.content,5000);
    save(form,work ? '保存修改' : '提交作业',async () => {
      const data = {activityId:a.id,content:content.value};
      if (work) await request('revise','PUT',data);
      else await request('submit','POST',{...data,answers:[]});
      await detail(a.id,1,work ? '修改已保存' : '作业已提交');
    });
  } else {
    a.questions.forEach((q,i) => {
      const card = el('fieldset');
      card.append(el('legend',(i+1) + '. ' + q.prompt));
      q.options.forEach((option,index) => {
        const label = el('label'), radio = el('input');
        Object.assign(radio,{type:'radio',name:'q'+q.id,value:index,required:true});
        label.append(radio,el('span',option));
        card.append(label);
      });
      form.append(card);
    });
    save(form,'交卷并查看分数',async () => {
      if (!confirm('交卷后无法修改，确认提交？')) return notify('');
      const data = new FormData(form);
      const answers = a.questions.map(q => ({questionId:q.id,index:Number(data.get('q'+q.id))}));
      await request('submit','POST',{activityId:a.id,content:'',answers});
      await detail(a.id,1,'交卷成功');
    });
  }
}
load(list);
