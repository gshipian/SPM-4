import "../../js/core.js";

const $ = id => document.getElementById(id);

const base = new URL("../../api/v1/", import.meta.url);

let page = 1;
const size = 10;
let total = 0;
let isTeacher = false;

async function request(path, method = "GET", data) {
    const options = {
        method,
        credentials: "same-origin",
        headers: {
            "X-SPM": "1",
            "Content-Type": "application/json"
        }
    };

    if (data !== undefined) {
        options.body = JSON.stringify(data);
    }

    const response = await fetch(
        new URL(path, base), options
    );

    if (response.status === 401) { alert("\u8bf7\u5148\u767b\u5f55"); window.location.replace("../account/index.html"); throw new Error("请先登录"); } const result = await response.json();

    if (!response.ok || result.code !== 0) {
        throw new Error(result.message || "请求失败");
    }

    return result.data;
}

function message(text) {
    $("message").textContent = text;
}

async function loadNotices() {
    try {
        const keyword = $("keyword").value.trim();

        const params = new URLSearchParams({ page, size }); if (keyword) params.set("keyword", keyword);

        const result = await request(
            "notice/list?" + params
        );

        total = result.total;

        $("noticeList").replaceChildren();

        if (!result.items.length) {
            message("暂无公告");
        } else {
            message("");
        }

        result.items.forEach(renderNotice);

        $("pageInfo").textContent =
            `第 ${page} 页，共 ${total} 条公告`;

        $("prevBtn").disabled = page <= 1;
        $("nextBtn").disabled = page * size >= total;

    } catch (error) {
        message(error.message);
    }
}

function createButton(text, action, className = "") {
    const button = document.createElement("button");
    button.textContent = text;
    button.className = className;

    button.onclick = async () => {
        try {
            await action();
        } catch (error) {
            message(error.message);
        }
    };

    return button;
}

function renderNotice(item) {
    const card = document.createElement("article");

    card.className = item.pinned
        ? "notice-card pinned"
        : "notice-card";

    const title = document.createElement("h3");

    title.textContent =
        (item.pinned ? "【置顶】" : "") + item.title;

    const body = document.createElement("p");
    body.textContent = item.body;

    const meta = document.createElement("p");
    meta.className = "notice-meta";
    meta.textContent = item.createdAt || "";

    const actions = document.createElement("div");
    actions.className = "notice-actions";

    actions.append(
        createButton("查看详情", () => showDetail(item.id))
    );

    if (isTeacher) {
        actions.append(
            createButton("修改", () => openForm(item)),

            createButton(
                item.pinned ? "取消置顶" : "置顶",
                async () => {
                    await request("notice/pin", "PUT", {
                        id: item.id,
                        pinned: !item.pinned
                    });

                    await loadNotices();
                    message("操作成功");
                }
            ),

            createButton("删除", async () => {
                if (!confirm("确定删除该公告吗？")) {
                    return;
                }

                await request(
                    "notice/item?id=" + item.id,
                    "DELETE"
                );

                if (page > 1 && total - 1 <= (page - 1) * size) {
                    page--;
                }

                await loadNotices();
                message("删除成功");

            }, "delete-btn")
        );
    }

    card.append(title, meta, body, actions);
    $("noticeList").append(card);
}

function openForm(item = null) {
    $("noticeForm").hidden = false;

    $("formTitle").textContent =
        item ? "修改公告" : "发布公告";

    $("noticeId").value = item ? item.id : "";
    $("title").value = item ? item.title : "";
    $("body").value = item ? item.body : "";
    $("pinned").checked = item ? item.pinned : false;

    $("title").focus();
}

async function saveNotice() {
    const id = $("noticeId").value;
    const title = $("title").value.trim();
    const body = $("body").value.trim();
    const pinned = $("pinned").checked;

    if (!title || !body) {
        message("请输入公告标题和内容");
        return;
    }

    $("saveBtn").disabled = true;

    try {
        if (id) {
            await request("notice/edit", "PUT", {
                id: Number(id),
                title,
                body,
                pinned
            });
        } else {
            await request("notice/publish", "POST", {
                title,
                body,
                pinned
            });

            page = 1;
        }

        $("noticeForm").hidden = true;

        await loadNotices();

        message(id ? "修改成功" : "发布成功");

    } catch (error) {
        message(error.message);
    } finally {
        $("saveBtn").disabled = false;
    }
}

async function showDetail(id) {
    const item = await request(
        "notice/item?id=" + id
    );

    $("detailTitle").textContent = item.title;
    $("detailTime").textContent = item.createdAt || "";
    $("detailBody").textContent = item.body;

    $("detailDialog").showModal();
}

$("searchBtn").onclick = () => {
    page = 1;
    loadNotices();
};

$("keyword").onkeydown = event => {
    if (event.key === "Enter") {
        page = 1;
        loadNotices();
    }
};

$("publishBtn").onclick = () => openForm();

$("saveBtn").onclick = saveNotice;

$("cancelBtn").onclick = () => {
    $("noticeForm").hidden = true;
};

$("prevBtn").onclick = () => {
    if (page > 1) {
        page--;
        loadNotices();
    }
};

$("nextBtn").onclick = () => {
    if (page * size < total) {
        page++;
        loadNotices();
    }
};

$("closeDetailBtn").onclick = () => {
    $("detailDialog").close();
};

async function init() {
    try {
        const user = await request("account/me");

        isTeacher = user.role === "TEACHER";

        $("publishBtn").hidden = !isTeacher;

        await loadNotices();

    } catch (error) {
        message(error.message);
    }
}

init();