import {api, url} from '../../js/core.js';

const $ = id => document.getElementById(id);
const KIND_LABEL = { VIDEO: '视频', DOC: '文档' };
const state = {
  me: null,
  page: 1,
  size: 10,
  category: '',
  keyword: '',
  total: 0,
  current: null,
  listSeq: 0,
};

function toLogin() {
  location.href = '../account/index.html';
}

function fail(err) {
  if (err && err.status === 401) {
    toLogin();
    return true;
  }
  return false;
}

function showNotice(text, kind) {
  const n = $('notice');
  n.textContent = text || '';
  n.className = 'res-notice' + (kind ? ' res-' + kind : '');
  n.hidden = !text;
}

function fmtBytes(n) {
  if (n < 1024) return `${n} B`;
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KiB`;
  return `${(n / (1024 * 1024)).toFixed(2)} MiB`;
}

function isTeacher() {
  return state.me && state.me.role === 'TEACHER';
}

async function init() {
  try {
    state.me = await api('account/me');
  } catch (e) {
    if (!fail(e)) showNotice('加载身份失败：' + e.message, 'error');
    return;
  }
  const roleLabel = isTeacher() ? '教师' : '学生';
  $('who').textContent = `当前用户：${state.me.displayName}（${roleLabel}）`;
  $('upload-section').hidden = !isTeacher();
  bindEvents();
  await loadList();
}

function bindEvents() {
  $('search-form').addEventListener('submit', ev => {
    ev.preventDefault();
    state.category = $('search-category').value.trim();
    state.keyword = $('search-keyword').value.trim();
    state.page = 1;
    loadList();
  });
  $('search-reset').addEventListener('click', () => {
    $('search-category').value = '';
    $('search-keyword').value = '';
    state.category = '';
    state.keyword = '';
    state.page = 1;
    loadList();
  });
  $('page-prev').addEventListener('click', () => {
    if (state.page > 1) {
      state.page -= 1;
      loadList();
    }
  });
  $('page-next').addEventListener('click', () => {
    state.page += 1;
    loadList();
  });
  $('upload-form').addEventListener('submit', onUpload);
  $('edit-toggle').addEventListener('click', openEditForm);
  $('edit-cancel').addEventListener('click', () => {
    $('edit-form').hidden = true;
  });
  $('edit-form').addEventListener('submit', onEdit);
  $('delete-btn').addEventListener('click', onDelete);
}

async function loadList() {
  const seq = ++state.listSeq;
  $('list-state').className = 'res-hint';
  $('list-state').textContent = '加载中…';
  const qs = new URLSearchParams();
  if (state.category) qs.set('category', state.category);
  if (state.keyword) qs.set('keyword', state.keyword);
  qs.set('page', String(state.page));
  qs.set('size', String(state.size));
  try {
    const data = await api('resource/list?' + qs.toString());
    if (seq !== state.listSeq) return;
    renderList(data);
  } catch (e) {
    if (fail(e)) return;
    if (seq !== state.listSeq) return;
    state.total = 0;
    const st = $('list-state');
    st.className = 'res-hint res-error';
    st.textContent = '加载失败：' + e.message + ' ';
    const retry = document.createElement('button');
    retry.type = 'button';
    retry.className = 'res-secondary';
    retry.textContent = '重试';
    retry.addEventListener('click', () => loadList());
    st.append(retry);
    $('list').replaceChildren();
    $('pager').hidden = true;
  }
}

function renderList(data) {
  state.total = data.total;
  const list = $('list');
  list.replaceChildren();
  if (!data.items.length) {
    $('list-state').textContent = '暂无资源';
    $('pager').hidden = true;
    return;
  }
  $('list-state').textContent = `共 ${data.total} 条资源`;
  for (const item of data.items) {
    const li = document.createElement('li');
    li.className = 'res-item';
    const info = document.createElement('div');
    info.className = 'res-item-info';
    const title = document.createElement('strong');
    title.textContent = item.title;
    const meta = document.createElement('span');
    meta.className = 'res-meta';
    meta.textContent = `${item.category} · ${KIND_LABEL[item.kind] || item.kind} · ${fmtBytes(item.bytes)} · ${item.downloadable ? '可下载' : '仅在线'}`;
    info.append(title, meta);
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'res-secondary';
    btn.textContent = '查看详情';
    btn.addEventListener('click', () => openDetail(item.id));
    li.append(info, btn);
    list.append(li);
  }
  const pages = Math.max(1, Math.ceil(data.total / data.size));
  $('pager').hidden = pages <= 1;
  $('page-info').textContent = `第 ${data.page} / ${pages} 页，共 ${data.total} 条`;
  $('page-prev').disabled = data.page <= 1;
  $('page-next').disabled = data.page >= pages;
}

async function openDetail(id) {
  try {
    const item = await api('resource/item?id=' + id);
    renderDetail(item);
  } catch (e) {
    if (!fail(e)) showNotice('加载详情失败：' + e.message, 'error');
  }
}

function renderDetail(item) {
  state.current = item;
  $('edit-form').hidden = true;
  const dl = $('detail');
  dl.replaceChildren();
  const rows = [
    ['编号', String(item.id)],
    ['标题', item.title],
    ['分类', item.category],
    ['类型', KIND_LABEL[item.kind] || item.kind],
    ['原文件名', item.originalName],
    ['大小', fmtBytes(item.bytes)],
    ['允许学生下载', item.downloadable ? '是' : '否'],
    ['上传教师编号', String(item.ownerId)],
  ];
  for (const [k, v] of rows) {
    const dt = document.createElement('dt');
    dt.textContent = k;
    const dd = document.createElement('dd');
    dd.textContent = v;
    dl.append(dt, dd);
  }

  const player = $('player');
  if (item.kind === 'VIDEO') {
    const src = url('resource/play?id=' + item.id).toString();
    player.hidden = false;
    if (player.getAttribute('src') !== src) {
      player.setAttribute('src', src);
      player.load();
    }
  } else {
    player.hidden = true;
    player.removeAttribute('src');
    player.load();
  }

  const link = $('download-link');
  const canDownload = isTeacher() || item.downloadable;
  link.hidden = !canDownload;
  if (canDownload) {
    link.href = url('resource/download?id=' + item.id).toString();
    link.textContent = `下载 ${item.originalName}`;
  } else {
    link.removeAttribute('href');
  }
  $('download-hint').hidden = canDownload;

  $('teacher-actions').hidden = !isTeacher();
  $('detail-section').hidden = false;
}

function openEditForm() {
  const item = state.current;
  if (!item || !isTeacher()) return;
  $('edit-id').value = String(item.id);
  $('edit-title').value = item.title;
  $('edit-category').value = item.category;
  $('edit-downloadable').checked = item.downloadable;
  $('edit-file').value = '';
  $('edit-submit').disabled = false;
  $('edit-form').hidden = false;
  $('edit-title').focus();
}

async function onUpload(ev) {
  ev.preventDefault();
  const btn = $('upload-submit');
  if (btn.disabled) return;
  const fileInput = $('upload-file');
  if (!fileInput.files.length) {
    showNotice('请选择要上传的文件', 'error');
    return;
  }
  const fd = new FormData();
  fd.append('title', $('upload-title').value);
  fd.append('category', $('upload-category').value);
  fd.append('downloadable', $('upload-downloadable').checked ? 'true' : 'false');
  fd.append('file', fileInput.files[0]);
  btn.disabled = true;
  try {
    const data = await api('resource/upload', 'POST', fd);
    showNotice(`上传成功，资源编号 ${data.id}`);
    $('upload-form').reset();
    $('upload-downloadable').checked = true;
    state.page = 1;
    await loadList();
  } catch (e) {
    if (!fail(e)) showNotice('上传失败：' + e.message, 'error');
  } finally {
    btn.disabled = false;
  }
}

async function onEdit(ev) {
  ev.preventDefault();
  const btn = $('edit-submit');
  if (btn.disabled) return;
  const item = state.current;
  if (!item) return;
  const fd = new FormData();
  fd.append('id', $('edit-id').value);
  fd.append('title', $('edit-title').value);
  fd.append('category', $('edit-category').value);
  fd.append('downloadable', $('edit-downloadable').checked ? 'true' : 'false');
  const fileInput = $('edit-file');
  if (fileInput.files.length) {
    fd.append('file', fileInput.files[0]);
  }
  btn.disabled = true;
  try {
    await api('resource/edit', 'PUT', fd);
    showNotice('修改已保存');
    $('edit-form').hidden = true;
    const fresh = await api('resource/item?id=' + item.id);
    renderDetail(fresh);
    await loadList();
  } catch (e) {
    if (!fail(e)) showNotice('保存失败：' + e.message, 'error');
  } finally {
    btn.disabled = false;
  }
}

async function onDelete() {
  const item = state.current;
  if (!item || !isTeacher()) return;
  if (!window.confirm(`确定删除资源「${item.title}」吗？删除后不可恢复。`)) return;
  const btn = $('delete-btn');
  if (btn.disabled) return;
  btn.disabled = true;
  try {
    await api('resource/item?id=' + item.id, 'DELETE');
    showNotice('资源已删除');
    state.current = null;
    $('detail-section').hidden = true;
    $('player').removeAttribute('src');
    $('player').load();
    await loadList();
  } catch (e) {
    if (!fail(e)) showNotice('删除失败：' + e.message, 'error');
  } finally {
    btn.disabled = false;
  }
}

init();
