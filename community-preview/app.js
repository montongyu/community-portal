const categories = {
  all: "全部话题",
  notice: "社区公告",
  discussion: "邻里讨论",
  question: "居民问答",
  event: "社区活动",
};

const topics = [
  {
    id: "welcome",
    category: "notice",
    title: "新居民指南：认识青禾社区",
    author: "社区服务站",
    date: "2026-11-17",
    pinned: true,
    body: "欢迎加入青禾社区！社区服务站位于东门旁，工作日 09:00–17:30 开放。门禁、楼道照明等公共设施问题可到服务站登记。\n\n想了解其他居民的经验，可以先搜索话题，再到「居民问答」发帖。社区公告会更新停水通知、服务时间和活动安排。",
    replies: [
      ["林阿姨", "东门服务站旁边就是社区宣传栏，路过可以一起看看。"],
      ["周先生", "刚搬来，收藏这个指南了。"],
    ],
  },
  {
    id: "market",
    category: "event",
    title: "周日邻里交换市集，带一件闲置来吧",
    author: "青禾志愿队",
    date: "2026-11-16",
    body: "周日 11 月 22 日 09:30，我们在中心花园举办邻里交换市集。欢迎带上干净完好的书籍、玩具或家居小物。想摆摊的邻居可以提前到场，志愿者会协助分配桌位。",
    replies: [
      ["许小姐", "我准备带几本儿童绘本，适合 3–5 岁。"],
      ["陈师傅", "到时帮忙摆桌，东门见。"],
      ["木木", "可以只来逛逛吗？"],
      ["青禾志愿队", "欢迎来逛，交换活动自愿参加。"],
    ],
  },
  {
    id: "light",
    category: "question",
    title: "楼道灯坏了，公共报修应该怎么登记？",
    author: "住在二栋的小林",
    date: "2026-11-15",
    body: "二栋西侧楼梯的灯昨晚没亮。公共区域的照明问题，需要去服务站登记还是联系物业？",
    replies: [
      ["社区服务站", "可以到服务站登记，请注明楼栋、楼层和靠近哪个楼梯口，便于维修人员定位。"],
      ["住在二栋的小林", "已经登记，谢谢！"],
    ],
  },
  {
    id: "books",
    category: "discussion",
    title: "一楼共享书架，大家想添些什么书？",
    author: "陈阿姨",
    date: "2026-11-14",
    body: "活动室旁边的共享书架还留着两层空位。我家可以先拿出一些绘本和园艺读物，邻居们有愿意分享的书也可以留言。",
    replies: [
      ["周先生", "我有一些旧杂志和城市散步指南。"],
      ["许小姐", "可以在书脊贴个颜色标签，方便区分儿童读物。"],
      ["陈阿姨", "好主意，周末一起整理。"],
    ],
  },
  {
    id: "water",
    category: "notice",
    title: "11 月 20 日二栋供水设施例行检修",
    author: "社区服务站",
    date: "2026-11-13",
    body: "计划于 11 月 20 日 14:00–16:00 检修二栋供水设施。作业期间部分住户可能短暂停水，请提前留备生活用水。若作业时间调整，将在社区公告里更新。",
    replies: [],
  },
  {
    id: "walk",
    category: "event",
    title: "青禾周末健走，一起沿河走一圈",
    author: "青禾志愿队",
    date: "2026-11-12",
    body: "11 月 28 日周六 08:00 在社区东门集合，沿河绿道往返约 3 公里，预计 1 小时。请穿方便行走的鞋，并带上饮用水。",
    replies: [["陈师傅", "这段绿道比较平坦，适合慢走。"]],
  },
];

const topicList = document.querySelector("#topic-list");
const topicTemplate = document.querySelector("#topic-template");
const search = document.querySelector("#search");
const topicDialog = document.querySelector("#topic-dialog");
const composeDialog = document.querySelector("#compose-dialog");
const composeForm = document.querySelector("#compose-form");
const composeButton = document.querySelector(".compose-button");
const categoryButtons = document.querySelectorAll("[data-category]");
const sortButtons = document.querySelectorAll("[data-sort]");
let category = "all";
let sort = "latest";
let previewCount = 0;

function formatDate(date) {
  const [, month, day] = date.split("-");
  return `${Number(month)}月${Number(day)}日`;
}

function renderTopics() {
  const query = search.value.trim().toLocaleLowerCase();
  const visibleTopics = topics
    .filter((topic) => {
      const matchesCategory = category === "all" || topic.category === category;
      const searchableText = [topic.title, topic.body, topic.author, categories[topic.category]].join(" ");
      return matchesCategory && searchableText.toLocaleLowerCase().includes(query);
    })
    .sort((first, second) => {
      const pinOrder = Number(Boolean(second.pinned)) - Number(Boolean(first.pinned));
      const replyOrder = sort === "popular" ? second.replies.length - first.replies.length : 0;
      return pinOrder || replyOrder || second.date.localeCompare(first.date);
    });

  document.querySelector("#topics-title").textContent = categories[category];
  document.querySelector("#topic-count").textContent = `共 ${visibleTopics.length} 条话题`;
  topicList.replaceChildren();

  if (visibleTopics.length === 0) {
    const empty = document.createElement("p");
    empty.className = "empty";
    empty.textContent = "没有找到话题，试试其他关键词或分类。";
    topicList.append(empty);
    return;
  }

  for (const topic of visibleTopics) {
    const row = topicTemplate.content.cloneNode(true);
    const title = row.querySelector(".topic-title");
    const tag = row.querySelector(".tag");
    row.querySelector(".topic").classList.add(topic.category);
    row.querySelector(".avatar").textContent = topic.author[0];
    tag.textContent = topic.pinned ? `置顶 · ${categories[topic.category]}` : categories[topic.category];
    row.querySelector(".topic-author").textContent = topic.author;
    row.querySelector(".topic-date").textContent = formatDate(topic.date);
    row.querySelector(".topic-excerpt").textContent = topic.body;
    row.querySelector(".reply-count").textContent = topic.replies.length;
    row.querySelector(".topic-replies").setAttribute("aria-label", `${topic.replies.length} 条回复`);
    title.textContent = topic.title;
    title.dataset.topic = topic.id;
    topicList.append(row);
  }
}

function setCategory(next) {
  category = next;
  for (const button of categoryButtons) {
    if (button.dataset.category === category) {
      button.setAttribute("aria-current", "page");
    } else {
      button.removeAttribute("aria-current");
    }
  }
  renderTopics();
}

function setSort(next) {
  sort = next;
  for (const button of sortButtons) {
    button.setAttribute("aria-pressed", String(button.dataset.sort === sort));
  }
  renderTopics();
}

function showTopic(topic) {
  const label = document.querySelector("#detail-category");
  label.className = `tag ${topic.category}`;
  label.textContent = categories[topic.category];
  document.querySelector("#detail-title").textContent = topic.title;
  document.querySelector("#detail-byline").textContent = `${topic.author} · ${formatDate(topic.date)}`;
  document.querySelector("#detail-body").textContent = topic.body;

  const replies = document.querySelector("#replies");
  const heading = document.createElement("h3");
  heading.textContent = topic.replies.length ? `${topic.replies.length} 条回复` : "暂无回复";
  replies.replaceChildren(heading);
  for (const [author, content] of topic.replies) {
    const reply = document.createElement("article");
    reply.className = "reply";
    const name = document.createElement("strong");
    name.textContent = author;
    const body = document.createElement("p");
    body.textContent = content;
    reply.append(name, body);
    replies.append(reply);
  }

  topicDialog.showModal();
}

for (const button of categoryButtons) {
  button.addEventListener("click", () => setCategory(button.dataset.category));
}
for (const button of sortButtons) {
  button.addEventListener("click", () => setSort(button.dataset.sort));
}
search.addEventListener("input", renderTopics);
search.form.addEventListener("submit", (event) => event.preventDefault());

document.addEventListener("click", (event) => {
  const trigger = event.target.closest("[data-topic]");
  if (trigger) {
    const topic = topics.find(({ id }) => id === trigger.dataset.topic);
    if (topic) showTopic(topic);
  }
});

composeButton.addEventListener("click", () => {
  composeDialog.showModal();
  composeForm.elements.title.focus();
});

for (const field of [composeForm.elements.title, composeForm.elements.body]) {
  field.addEventListener("input", () => field.setCustomValidity(""));
}

composeForm.addEventListener("submit", (event) => {
  event.preventDefault();
  const titleField = composeForm.elements.title;
  const bodyField = composeForm.elements.body;
  const title = titleField.value.trim();
  const body = bodyField.value.trim();
  titleField.setCustomValidity(title ? "" : "请输入话题标题。");
  bodyField.setCustomValidity(body ? "" : "请输入话题内容。");
  if (!composeForm.reportValidity()) return;

  const topic = {
    id: `preview-${++previewCount}`,
    category: composeForm.elements.category.value,
    title,
    body,
    author: "预览访客",
    date: new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Singapore" }).format(new Date()),
    replies: [],
  };
  topics.unshift(topic);
  composeForm.reset();
  composeDialog.close();
  search.value = "";
  setCategory(topic.category);
  setSort("latest");
  const newTopicButton = topicList.querySelector(`[data-topic="${topic.id}"]`);
  newTopicButton.focus();
});

renderTopics();
