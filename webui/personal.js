"use strict";
const $ = (id) => document.getElementById(id);
const base = "/api/personal";
const labels = {pending:"原件已保存，等待处理",ready:"可查询",partial:"部分可查询",failed:"处理失败",unsupported:"原件已保存，暂不支持提取正文"};
let revision, nextCursor, documentId, refreshSequence = 0, pollTimer;
let pendingNote = null, reading = null, correction = null;
const kinds = { source: "原始资料", fact: "事实记录", decision: "决策", inference: "AI 推论", note: "普通笔记" };
const states = { superseded: "已被更正，仅供追溯", expired: "已到期", changed: "正文已更改，需重新确认" };
function describe(item) {
  const memory = item.memory || {};
  const labels = [kinds[memory.kind] || item.format];
  if (["fact", "decision"].includes(memory.kind)) labels.push(memory.confirmed ? "人工确认" : "待人工确认");
  if (states[memory.status]) labels.push(states[memory.status]);
  if (memory.expiresAt) labels.push("到期 " + new Date(memory.expiresAt).toLocaleString());
  if (item.citationState === "incomplete") labels.push("部分引用已失效或不可见");
  if (item.freshness === "stale") labels.push("索引待更新");
  return labels.join(" · ");
}
try { pendingNote = JSON.parse(sessionStorage.getItem("kb.pendingNote") || "null"); } catch { sessionStorage.removeItem("kb.pendingNote"); }
async function request(path, options = {}) {
  const headers = new Headers(options.headers || {});
  if (options.method && options.method !== "GET") headers.set("X-KB-CSRF", "1");
  const response = await fetch(base + path, {...options, headers, redirect:"error"});
  let envelope;
  try { envelope = await response.json(); } catch { throw new Error("连接或登录状态异常，请刷新页面重新登录。"); }
  if (!response.ok) { const error = new Error(`${envelope.error?.message || "请求失败"}（${envelope.error?.code || response.status}）`); error.status = response.status; throw error; }
  return envelope.data;
}
function say(message) { $("notice").textContent = message; }
function link(id, title, rev) {
  const a = document.createElement("a");
  a.href = "/webui/documents/" + encodeURIComponent(id) + (rev ? "?revision=" + encodeURIComponent(rev) : "");
  a.textContent = title;
  return a;
}
$("searchForm").addEventListener("submit", async event => {
  event.preventDefault();
  const query = $("query").value.trim(), kind = $("kindFilter").value;
  if (!query) return;
  $("searchButton").disabled = true;
  $("results").replaceChildren();
  $("evidence").textContent = "正在查找…";
  try {
    const result = await request("/search", { method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ query, filters: kind ? { memoryKinds: [kind] } : undefined }) });
    for (const item of result.items) {
      const li = document.createElement("li"), meta = document.createElement("small"), excerpt = document.createElement("p");
      meta.textContent = [describe(item), item.location?.label, item.canCite ? "可核对原文" : "仅供参考"].filter(Boolean).join(" · ");
      excerpt.textContent = item.excerpt;
      li.append(link(item.documentId, item.title, item.revision), meta, excerpt);
      $("results").append(li);
    }
    const status = result.evidenceStatus === "available" ? "找到可核对的来源，请打开原文确认。" : "现有证据不足，无法据此确认答案。";
    $("evidence").textContent = [status, ...(result.diagnostics || []).map(d => d.message)].join(" ");
  } catch (error) { $("evidence").textContent = error.message; }
  finally { $("searchButton").disabled = false; }
});
async function refresh() {
  const sequence = ++refreshSequence;
  const [imports, recent] = await Promise.all([request("/imports"), request("/documents")]);
  if (sequence !== refreshSequence) return;
  $("imports").replaceChildren();
  for (const item of imports.items) {
    const li = document.createElement("li"), text = document.createElement("span"), state = document.createElement("small");
    text.textContent = item.filename; state.textContent = (labels[item.state] || item.state) + ((item.diagnostics || []).length ? "；" + item.diagnostics.join("；") : ""); li.append(text, state);
    if (["ready","partial"].includes(item.state)) li.append(link(item.documentId, "阅读"));
    if (["failed","unsupported","partial"].includes(item.state)) {
      const retry = document.createElement("button"); retry.textContent = "重新处理";
      retry.addEventListener("click", async () => { retry.disabled = true; try { await request(`/imports/${encodeURIComponent(item.id)}/retry`, {method:"POST",headers:{"Content-Type":"application/json"},body:"{}"}); await refresh(); } catch(error) { say(error.message); retry.disabled=false; } }); li.append(retry);
    }
    const original = document.createElement("a"); original.href=`${base}/documents/${encodeURIComponent(item.documentId)}/original`; original.textContent="原件"; original.download=""; li.append(original);
    $("imports").append(li);
  }
  if (!imports.items.length) $("imports").textContent="还没有上传资料。";
  $("recent").replaceChildren();
  for (const item of recent.items) { const li=document.createElement("li"), detail=document.createElement("small"); detail.textContent=`${describe(item)} · ${new Date(item.updatedAt).toLocaleString()}`; li.append(link(item.documentId,item.title,item.revision),detail); $("recent").append(li); }
  if (!recent.items.length) $("recent").textContent="保存一份资料或笔记后，会显示在这里。";
}
$("refresh").addEventListener("click", () => refresh().catch(error => say(error.message)));
$("uploadForm").addEventListener("submit", async event => {
  event.preventDefault(); const files=Array.from($("files").files);
  if (files.some(file=>file.size>100000000)) { say("单个文件不能超过 100 MB。"); return; }
  $("uploadButton").disabled=true;
  try {
    for (let i=0;i<files.length;i++) { $("uploadStatus").textContent=`正在保存 ${i+1}/${files.length}：${files[i].name}`; const data=new FormData(); data.append("file",files[i]); await request("/uploads",{method:"POST",body:data}); }
    $("uploadStatus").textContent="原件已保存。正文处理进度见下方列表。"; $("files").value=""; await refresh();
  } catch(error) { $("uploadStatus").textContent=`${error.message}。已完成的上传不会撤销；连接中断时先刷新确认状态。`; }
  finally { $("uploadButton").disabled=false; }
});
function lockNote(locked) {
  for (const id of ["title","content","tags","memoryKind","expiresAt","correct","noteButton","cancelCorrection"]) $(id).disabled=locked;
}
function setCorrection(value) {
  correction = value;
  $("noteHeading").textContent = value ? "更正笔记" : "新建笔记";
  $("noteButton").textContent = value ? "保存新版并取代旧版" : "保存笔记";
  $("cancelCorrection").hidden = $("correctionInfo").hidden = !value;
}
function fillForm(body) {
  $("title").value = body.title;
  $("content").value = body.content;
  $("tags").value = body.tags.join(", ");
  $("memoryKind").value = body.memory?.kind || "note";
  if (body.memory?.expiresAt) {
    const expiry = new Date(body.memory.expiresAt);
    $("expiresAt").value = new Date(expiry.getTime() - expiry.getTimezoneOffset() * 60000).toISOString().slice(0,19);
  } else $("expiresAt").value = "";
  if (body.memory?.supersedes) setCorrection({
    supersedes: body.memory.supersedes, collectionId: body.collectionId, citations: body.citations || []
  });
}
$("correct").addEventListener("click", () => {
  if (!reading || nextCursor || pendingNote) return;
  if (($("title").value || $("content").value) && !confirm("用当前笔记替换表单里的草稿？")) return;
  const { kind, expiresAt, status } = reading.memory;
  fillForm({ title: reading.title, content: $("readingContent").textContent, tags: reading.tags,
    memory: { kind, expiresAt: status === "expired" ? null : expiresAt, supersedes: { documentId, revision } },
    collectionId: reading.collectionIds[0],
    citations: reading.citations.map(({documentId,revision,location}) => ({documentId,revision,location})) });
  $("title").focus();
});
$("cancelCorrection").addEventListener("click", () => { $("noteForm").reset(); setCorrection(null); });
function rememberNote(value) { pendingNote=value; if(value) sessionStorage.setItem("kb.pendingNote",JSON.stringify(value)); else sessionStorage.removeItem("kb.pendingNote"); }
async function reconcileNote() {
  if (!pendingNote) return;
  lockNote(true);
  try {
    let result;
    try { result=await request(`/note-creations/${pendingNote.key}`); }
    catch(error) {
      if(error.status!==404) throw error;
      try { result=await request("/notes",{method:"POST",headers:{"Content-Type":"application/json","Idempotency-Key":pendingNote.key},body:JSON.stringify(pendingNote.body)}); }
      catch(rejected) {
        if([400,403,404,409,413,415,422].includes(rejected.status)) {
          rememberNote(null); clearTimeout(pollTimer); lockNote(false);
          $("noteStatus").textContent=`请求未被接受：${rejected.message}。草稿已保留，请修改后重新提交。`;
          return;
        }
        throw rejected;
      }
    }
    if(result.state==="pending") { $("noteStatus").textContent="已接收，正在保存…"; pollTimer=setTimeout(reconcileNote,3000); return; }
    rememberNote(null); lockNote(false);
    if(result.state==="succeeded") { $("noteStatus").replaceChildren(document.createTextNode(result.indexState==="ready"?"已保存，可查询。 ":"已保存，索引尚未就绪。 "),link(result.documentId,"阅读笔记")); if (correction) {
      $("correct").hidden = true;
      $("readingKind").textContent = "旧版本已被更正，请打开刚保存的新版。";
      $("results").replaceChildren();
      $("evidence").textContent = "";
    }
    $("noteForm").reset(); setCorrection(null); await refresh(); }
    else $("noteStatus").textContent="保存失败，可修改后重新提交。";
  } catch(error) { $("noteStatus").textContent=`保存结果待确认：${error.message}。保留原请求，恢复连接后继续核对。`; pollTimer=setTimeout(reconcileNote,10000); }
}
$("noteForm").addEventListener("submit", async event => {
  event.preventDefault(); if(pendingNote) return;
  const body={title:$("title").value.trim(),content:$("content").value,format:"markdown",tags:$("tags").value.split(/[,，]/).map(x=>x.trim()).filter(Boolean)};
  body.memory = { kind: $("memoryKind").value };
  if ($("expiresAt").value) {
    const expiry = new Date($("expiresAt").value);
    if (!(expiry.getTime() > Date.now())) { say("到期时间应晚于现在。"); return; }
    body.memory.expiresAt = expiry.toISOString();
  }
  if (correction) {
    body.memory.supersedes = correction.supersedes;
    body.collectionId = correction.collectionId;
    body.citations = correction.citations;
  }
  if(Array.from(body.title).length>200 || body.tags.length>20 || body.tags.some(tag=>Array.from(tag).length>100)) { say("标题最多 200 字符；标签最多 20 个，每个最多 100 字符。"); return; }
  if(!body.title || !body.content || Array.from(body.content).length>100000 || new TextEncoder().encode(JSON.stringify(body)).length>262144) { say("请填写标题与正文；正文最多 100,000 字符，请求不超过 256 KiB。"); return; }
  rememberNote({key:crypto.randomUUID(),body}); await reconcileNote();
});
async function readMore() {
  $("more").disabled=true;
  try {
    const params=new URLSearchParams(); if(revision) params.set("revision",revision); if(nextCursor) params.set("cursor",nextCursor);
    const item=await request(`/documents/${encodeURIComponent(documentId)}?${params}`);
    $("readingTitle").textContent=item.title; $("readingContent").textContent+=item.content; revision=item.revision; nextCursor=item.nextCursor;
    reading = item;
    $("readingKind").textContent = describe(item) + " · " + item.revision;
    $("correct").hidden = Boolean(nextCursor) || item.source.kind !== "note" || !["current","expired"].includes(item.memory.status);
    $("references").replaceChildren();
    const previous = item.memory.supersedes;
    if (previous) $("references").append(link(previous.documentId, "查看被取代的旧版", previous.revision));
    for (const ref of item.citations) $("references").append(link(ref.documentId, "依据 · " + ref.source.displayName, ref.revision));
    $("more").hidden=!nextCursor; $("download").hidden=item.source.kind!=="import"; $("download").href=`${base}/documents/${encodeURIComponent(documentId)}/original`;
  } catch(error) { say(error.message); } finally { $("more").disabled=false; }
}
$("more").addEventListener("click",readMore);
const match=location.pathname.match(/^\/webui\/documents\/([A-Za-z0-9_-]+)$/);
if(match) { revision = new URLSearchParams(location.search).get("revision"); documentId=match[1]; $("reader").hidden=false; readMore(); }
if(pendingNote) { fillForm(pendingNote.body); reconcileNote(); }
refresh().catch(error=>say(error.message));
window.addEventListener("pagehide",()=>clearTimeout(pollTimer));
