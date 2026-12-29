import { api } from '../../js/core.js';

const view = {
  guest: document.getElementById('guest'),
  member: document.getElementById('member'),
  teacher: document.getElementById('teacher')
};
const notice = document.getElementById('notice');
const studentsStatus = document.getElementById('students-status');
const studentsBody = document.getElementById('students-body');
const pageInfo = document.getElementById('page-info');

let me = null;
let page = 1;
let total = 0;
const PAGE_SIZE = 10;

function show(name) {
  Object.entries(view).forEach(([key, node]) => { node.hidden = key !== name; });
}

function say(text, isError = false) {
  notice.textContent = text;
  notice.classList.toggle('error', isError);
}

function message(error, fallback) {
  if (error && error.status === 401) {
    show('guest');
    say('登录状态已失效，请重新登录', true);
    return;
  }
  say(fallback, true);
}

async function guard(button, action) {
  button.disabled = true;
  try {
    await action();
  } finally {
    button.disabled = false;
  }
}

async function boot() {
  try {
    me = await api('account/me');
    enterMember();
  } catch (error) {
    if (error.status === 401) {
      show('guest');
    } else {
      show('guest');
      say('加载失败，请刷新重试', true);
    }
  }
}

function enterMember() {
  show('member');
  document.getElementById('me-name').textContent = me.displayName;
  document.getElementById('me-role').textContent = me.role === 'TEACHER' ? '教师' : '学生';
  document.getElementById('profile-display').value = me.displayName;
  document.getElementById('close-password').value = '';
  if (me.role === 'TEACHER') {
    view.teacher.hidden = false;
    page = 1;
    loadStudents();
  }
}

document.getElementById('login-form').addEventListener('submit', (event) => {
  event.preventDefault();
  const button = document.getElementById('login-submit');
  guard(button, async () => {
    try {
      await api('account/login', 'POST', {
        username: document.getElementById('login-username').value,
        password: document.getElementById('login-password').value
      });
      location.assign('../../index.html');
    } catch (error) {
      if (error.status === 401) {
        say('用户名或密码错误', true);
      } else {
        message(error, '登录失败，请检查输入');
      }
    }
  });
});

document.getElementById('register-form').addEventListener('submit', (event) => {
  event.preventDefault();
  const button = document.getElementById('register-submit');
  const username = document.getElementById('reg-username').value;
  guard(button, async () => {
    try {
      await api('account/register', 'POST', {
        username,
        password: document.getElementById('reg-password').value,
        displayName: document.getElementById('reg-display').value
      });
      document.getElementById('login-username').value = username.trim().toLowerCase();
      document.getElementById('register-form').reset();
      say('注册成功，请使用新账号登录');
    } catch (error) {
      if (error.status === 409) {
        say('用户名已被占用，请换一个', true);
      } else {
        message(error, '注册失败，请检查输入');
      }
    }
  });
});

document.getElementById('profile-form').addEventListener('submit', (event) => {
  event.preventDefault();
  const button = document.getElementById('profile-submit');
  guard(button, async () => {
    try {
      me = await api('account/profile', 'PUT', {
        displayName: document.getElementById('profile-display').value
      });
      document.getElementById('me-name').textContent = me.displayName;
      say('资料已保存');
    } catch (error) {
      message(error, '保存失败，请检查昵称');
    }
  });
});

document.getElementById('password-form').addEventListener('submit', (event) => {
  event.preventDefault();
  const button = document.getElementById('password-submit');
  guard(button, async () => {
    try {
      await api('account/password', 'PUT', {
        password: document.getElementById('pwd-old').value,
        newPassword: document.getElementById('pwd-new').value
      });
      document.getElementById('password-form').reset();
      say('密码已修改，请重新登录');
      setTimeout(() => location.reload(), 800);
    } catch (error) {
      if (error.status === 403) {
        say('当前密码不正确', true);
      } else {
        message(error, '修改失败，请检查新密码');
      }
    }
  });
});

document.getElementById('logout').addEventListener('click', () => {
  guard(document.getElementById('logout'), async () => {
    try {
      await api('account/logout', 'POST', {});
    } catch (error) {
      /* 会话已失效也按退出处理 */
    }
    me = null;
    view.teacher.hidden = true;
    show('guest');
    say('已退出登录');
  });
});

document.getElementById('close-account').addEventListener('click', () => {
  const password = document.getElementById('close-password').value;
  if (!password) {
    say('请先输入密码', true);
    return;
  }
  if (!window.confirm('注销后账号不可恢复，确认继续？')) {
    return;
  }
  guard(document.getElementById('close-account'), async () => {
    try {
      await api('account/me?password=' + encodeURIComponent(password), 'DELETE');
      me = null;
      view.teacher.hidden = true;
      show('guest');
      say('账号已注销');
    } catch (error) {
      if (error.status === 403) {
        say('密码不正确', true);
      } else {
        message(error, '注销失败');
      }
    }
  });
});

async function loadStudents() {
  studentsStatus.textContent = '加载中…';
  studentsBody.replaceChildren();
  try {
    const data = await api('account/students?page=' + page + '&size=' + PAGE_SIZE);
    total = data.total;
    if (data.items.length === 0) {
      studentsStatus.textContent = '暂无学生';
    } else {
      studentsStatus.textContent = '';
      data.items.forEach(renderStudent);
    }
    pageInfo.textContent = '第 ' + data.page + ' 页 / 共 ' + Math.max(1, Math.ceil(total / PAGE_SIZE)) + ' 页';
    document.getElementById('prev-page').disabled = data.page <= 1;
    document.getElementById('next-page').disabled = data.page * PAGE_SIZE >= total;
  } catch (error) {
    if (error.status === 401) {
      show('guest');
      say('登录状态已失效，请重新登录', true);
      return;
    }
    studentsStatus.textContent = '加载失败';
    const row = document.createElement('tr');
    const cell = document.createElement('td');
    cell.colSpan = 4;
    const retry = document.createElement('button');
    retry.type = 'button';
    retry.textContent = '重试';
    retry.addEventListener('click', loadStudents);
    cell.append(retry);
    row.append(cell);
    studentsBody.replaceChildren(row);
  }
}

function renderStudent(member) {
  const row = document.createElement('tr');
  const name = document.createElement('td');
  name.textContent = member.username;
  const display = document.createElement('td');
  display.textContent = member.displayName;
  const state = document.createElement('td');
  state.textContent = member.state === 'ACTIVE' ? '正常' : '已停用';
  const action = document.createElement('td');
  const button = document.createElement('button');
  button.type = 'button';
  button.textContent = member.state === 'ACTIVE' ? '停用' : '启用';
  button.addEventListener('click', () => toggle(member, button));
  action.append(button);
  row.append(name, display, state, action);
  studentsBody.append(row);
}

function toggle(member, button) {
  const next = member.state === 'ACTIVE' ? 'DISABLED' : 'ACTIVE';
  const label = next === 'DISABLED' ? '停用' : '启用';
  if (!window.confirm('确认' + label + '学生 ' + member.username + '？')) {
    return;
  }
  guard(button, async () => {
    try {
      await api('account/status', 'PUT', { studentId: member.id, state: next });
      studentsStatus.textContent = '已' + label + ' ' + member.username;
      await loadStudents();
    } catch (error) {
      message(error, label + '失败');
    }
  });
}

document.getElementById('prev-page').addEventListener('click', () => {
  if (page > 1) {
    page -= 1;
    loadStudents();
  }
});

document.getElementById('next-page').addEventListener('click', () => {
  if (page * PAGE_SIZE < total) {
    page += 1;
    loadStudents();
  }
});

boot();
