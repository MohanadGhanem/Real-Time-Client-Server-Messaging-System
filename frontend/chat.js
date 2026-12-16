/* Linkline: authenticated frontend for the CSEN503 Java/Javalin backend.
   One UI for WebSocket or HTTP POST + SSE; both use the same SQL Server data. */
(() => {
  'use strict';
  const $ = id => document.getElementById(id);
  const state = {
    me: null, mode: new URLSearchParams(location.search).get('mode'),
    chats: new Map(), messages: new Map(), syncCursors: new Map(), selected: null,
    filter: 'all', knownUsers: new Map(), selectedGroupMembers: new Set(),
    directory: [], dialogMode: 'private', pending: new Map(), directorySearchId: 0,
    socket: null, events: null, ready: false, sessionEnding: false,
    reconnectTimer: null, periodicTimer: null, reconnectDelay: 1000,
    catchUpPromise: null, refreshPromise: null, directoryTimer: null,
    activeConnect: 0, httpOutboxes: new Map()
  };
  let toastTimer = null;
  const formHeaders = {'Content-Type':'application/x-www-form-urlencoded'};
  const messagesFor = conversationId => {
    const id = Number(conversationId);
    if (!state.messages.has(id)) state.messages.set(id, new Map());
    return state.messages.get(id);
  };
  const randomId = () => globalThis.crypto?.randomUUID?.() || `${Date.now()}-${Math.random().toString(36).slice(2)}-${++idCounter}`;
  let idCounter = 0;
  const fmtTime = value => {
    if (!value) return '';
    const date = new Date(value);
    return Number.isNaN(+date) ? '' : date.toLocaleTimeString([], {hour:'numeric', minute:'2-digit'});
  };
  const fmtDay = value => {
    const d = new Date(value);
    if (Number.isNaN(+d)) return 'Messages';
    return d.toLocaleDateString([], {weekday:'short', month:'short', day:'numeric', year:'numeric'});
  };
  const userName = u => u?.displayName || u?.username || 'Unknown user';
  const initials = name => (String(name || '?').split(/\s+/).filter(Boolean).slice(0,2).map(w => w[0].toUpperCase()).join('') || '?');
  const errorText = err => err?.message || 'Something went wrong.';

  async function api(path, options={}) {
    let response;
    try { response = await fetch(path,{...options,credentials:'same-origin',cache:'no-store'}); }
    catch { throw new Error('Cannot reach the server. Check your connection.'); }
    const raw = await response.text();
    let value = raw;
    try { value = raw ? JSON.parse(raw) : {}; } catch { /* plain-text error */ }
    if (response.status === 401 && !state.sessionEnding) {
      stopLive();
      location.replace('/login.html');
      throw new Error('Session expired. Please log in again.');
    }
    if (!response.ok) {
      throw new Error(typeof value === 'object' ? (value.error || `Request failed (${response.status})`) : (value || `Request failed (${response.status})`));
    }
    return value;
  }
  function postForm(path, data) {
    return api(path,{method:'POST',headers:formHeaders,body:new URLSearchParams(data)});
  }
  function toast(message) {
    $('toast').textContent = message;
    $('toast').hidden = false;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => { $('toast').hidden = true; }, 4800);
  }
  function setStatus(text, online=false) {
    state.ready = online;
    $('connectionStatus').textContent = text;
    $('liveDot').className = `live-dot ${online ? 'live':'offline'}`;
    $('sendMessage').disabled = !online && state.mode === 'ws';
    if (state.selected) updateComposer();
  }
  function rememberMessage(message) {
    if (!message || !Number.isSafeInteger(Number(message.id)) || !Number.isSafeInteger(Number(message.conversationId))) return false;
    if (Number(message.id) < 1 || Number(message.conversationId) < 1) return false;
    const conversationMessages = messagesFor(message.conversationId);
    const exists = conversationMessages.has(Number(message.id));
    conversationMessages.set(Number(message.id), message);
    if (message.clientMessageId) state.pending.delete(message.clientMessageId);
    return !exists;
  }
  // A live message can have a *higher* ID than older missed messages.
  // Only advance recovery cursors after a successful history/sync fetch.
  function syncedCursor(conversationId) {
    return state.syncCursors.get(Number(conversationId)) || 0;
  }
  function lastMessage(conversationId) {
    const messages = [...messagesFor(conversationId).values()];
    if (!messages.length) return null;
    messages.sort((a,b) => Number(b.id) - Number(a.id));
    return messages[0];
  }
  function newAvatar(name, group=false, extra='') {
    const el = document.createElement('div');
    el.className = `avatar ${group ? 'group' : extra}`;
    el.textContent = group ? '●●' : initials(name);
    return el;
  }
  function chatLabel(chat) { return chat.name || 'Conversation'; }
  function preview(chat) {
    if (!chat.conversationId) return 'Send a message to start chatting';
    const last = lastMessage(chat.conversationId);
    return last ? `${chat.type === 'group' ? last.sender + ': ' : ''}${last.text}` : (chat.type === 'group' ? `${chat.members.length} group members` : 'Start chatting');
  }
  function sortedChats() {
    return [...state.chats.values()]
      .filter(c => state.filter === 'all' || c.type === state.filter)
      .filter(c => `${chatLabel(c)} ${c.username || ''}`.toLowerCase().includes($('searchChats').value.trim().toLowerCase()))
      .sort((a,b) => (Number(lastMessage(b.conversationId)?.id || 0) - Number(lastMessage(a.conversationId)?.id || 0)) || chatLabel(a).localeCompare(chatLabel(b)));
  }
  function renderList() {
    const container = $('conversationList');
    const fragment = document.createDocumentFragment();
    const chats = sortedChats();
    if (!chats.length) {
      const p = document.createElement('div'); p.className='list-empty';
      p.textContent = $('searchChats').value ? 'No matching conversations.' : 'No conversations yet. Click + to start a chat or group.';
      fragment.append(p);
    }
    for (const chat of chats) {
      const item = document.createElement('button');
      item.type = 'button'; item.className = `conversation-item ${state.selected === chat.key ? 'active' : ''}`;
      item.setAttribute('aria-label', `Open ${chatLabel(chat)}`);
      item.append(newAvatar(chatLabel(chat),chat.type === 'group'));
      const main = document.createElement('div'); main.className='conversation-main';
      const titleLine=document.createElement('div');titleLine.className='conversation-line';
      const title=document.createElement('span');title.className='conversation-title';title.textContent=chatLabel(chat);
      const clock=document.createElement('time');clock.className='conversation-time'; clock.textContent=fmtTime(lastMessage(chat.conversationId)?.createdAt);
      titleLine.append(title,clock);
      const sub=document.createElement('div');sub.className='conversation-sub';
      const p=document.createElement('span');p.className='conversation-preview';p.textContent=preview(chat);sub.append(p);
      main.append(titleLine,sub);item.append(main);item.addEventListener('click',()=>selectChat(chat.key));fragment.append(item);
    }
    container.replaceChildren(fragment);
  }
  function selectChat(key) {
    if (!state.chats.has(key)) return;
    state.selected=key;
    $('appBody').classList.add('has-chat');
    renderList();renderChat();
    $('messageInput').focus();
  }
  function updateComposer() {
    const chat=state.chats.get(state.selected);
    if (!chat) return;
    $('messageInput').disabled=false;
    $('sendMessage').disabled=state.mode==='ws' && !state.ready;
    $('composerFeedback').textContent = state.mode==='ws' && !state.ready ? 'Reconnecting… Messages can be sent once the connection returns.' : '';
  }
  function renderChat() {
    const chat=state.chats.get(state.selected);
    $('activeChat').hidden = !chat;
    $('emptyState').hidden=!!chat;
    if (!chat) return;
    $('chatTitle').textContent=chatLabel(chat);
    $('chatSubtitle').textContent=chat.type==='group' ? `${chat.members.length} members · Group chat` : (chat.username ? `@${chat.username} · Private chat` : 'Private chat');
    $('chatAvatar').replaceWith(Object.assign(newAvatar(chatLabel(chat),chat.type==='group'),{id:'chatAvatar'}));
    const view=$('messages');
    const wasNearBottom=view.scrollHeight-view.scrollTop-view.clientHeight < 110;
    const items=chat.conversationId ? [...messagesFor(chat.conversationId).values()].sort((a,b)=>Number(a.id)-Number(b.id)) : [];
    const frag=document.createDocumentFragment(); let lastDay='';
    if (!items.length && ![...state.pending.values()].some(p=>p.key===chat.key)) {
      const empty=document.createElement('div');empty.className='conversation-blank';
      empty.textContent='No messages yet. Say hello to start the conversation.';frag.append(empty);
    }
    for (const item of items) {
      const day=fmtDay(item.createdAt);
      if (day!==lastDay) {const divider=document.createElement('div');divider.className='day-divider';divider.textContent=day;frag.append(divider);lastDay=day;}
      frag.append(messageBubble(item,Number(item.senderUserId)===Number(state.me.userId),chat.type==='group'));
    }
    for (const p of state.pending.values()) {
      if (p.key!==chat.key) continue;
      const pendingBubble=messageBubble({text:p.text,sender:state.me.displayName,createdAt:new Date(p.createdAt).toISOString()},true,chat.type==='group',p);
      frag.append(pendingBubble);
    }
    view.replaceChildren(frag);
    if (wasNearBottom || state.lastRenderedKey !== chat.key) view.scrollTop=view.scrollHeight;
    state.lastRenderedKey=chat.key;
    updateComposer();
  }
  function messageBubble(message,isMine,isGroup,pending=null) {
    const row=document.createElement('div');row.className=`message-row ${isMine?'mine':''}`;
    const bubble=document.createElement('div');bubble.className='bubble';
    if (isGroup) {const name=document.createElement('strong');name.className='sender-name';name.textContent=isMine?'You':message.sender;bubble.append(name);}
    const text=document.createElement('div');text.className='message-text';text.textContent=message.text;bubble.append(text);
    const footer=document.createElement('div');footer.className='bubble-footer';
    const time=document.createElement('time');time.textContent=fmtTime(message.createdAt);footer.append(time);
    if (pending) {
      const status=document.createElement('span');status.textContent=pending.failed?'Failed':pending.sending?'Sending…':state.mode==='sse'?'Queued…':'Sending…';if(pending.failed)status.className='message-failed';footer.append(status);
      if(pending.failed) {const retry=document.createElement('button');retry.className='retry';retry.type='button';retry.textContent='Retry';retry.onclick=()=>sendPending(pending);footer.append(retry);}
    } else if(isMine) {const tick=document.createElement('span');tick.className='tick';tick.setAttribute('aria-label','Saved');tick.textContent='✓';footer.append(tick);}
    bubble.append(footer);row.append(bubble);return row;
  }

  async function refreshConversations() {
    if (state.refreshPromise) return state.refreshPromise;
    state.refreshPromise=(async () => {
      const [privateResult,groupResult]=await Promise.all([api('/api/private/conversations'),api('/api/groups')]);
      const next=new Map();
      for (const p of (privateResult.conversations||[])) {
        const key=`p:${p.conversationId}`;
        next.set(key,{key,type:'private',conversationId:Number(p.conversationId),otherUserId:Number(p.otherUserId),name:p.otherDisplayName || p.otherUsername || `User ${p.otherUserId}`,username:p.otherUsername || ''});
        state.knownUsers.set(Number(p.otherUserId),{userId:Number(p.otherUserId),displayName:p.otherDisplayName,username:p.otherUsername});
      }
      for (const g of (groupResult.groups||[])) {
        const key=`g:${g.conversationId}`;
        next.set(key,{key,type:'group',conversationId:Number(g.conversationId),groupId:Number(g.id),name:g.name,members:g.members||[],adminId:g.adminId});
      }
      // Preserve an unsaved private draft, which does not exist in the SQL database yet.
      for (const [key,chat] of state.chats) {
        if (chat.type==='private' && !chat.conversationId) {
          const existing=[...next.values()].find(c=>c.type==='private' && c.otherUserId===chat.otherUserId);
          if (existing && state.selected===key) state.selected=existing.key;
          else if(!existing) next.set(key,chat);
        }
      }
      state.chats=next;
      renderList();
      if (state.selected && state.chats.has(state.selected)) renderChat();
      return [...next.values()];
    })();
    try {return await state.refreshPromise;} finally {state.refreshPromise=null;}
  }
  async function loadPrivateHistory(chat) {
    let cursor=syncedCursor(chat.conversationId);
    for (let i=0;i<1000;i++) {
      const page=await api(`/api/private/conversations/${encodeURIComponent(chat.conversationId)}/messages?afterId=${cursor}&limit=100`);
      for (const m of (page.messages||[])) rememberMessage(m);
      const next=Number(page.nextAfterId ?? cursor);
      if (next > cursor) {state.syncCursors.set(Number(chat.conversationId), next);cursor=next;}
      if(!page.hasMore || next<=0 || !(page.messages||[]).length) break;
    }
  }
  async function loadGroupSync(chats) {
    const groups=chats.filter(c=>c.type==='group');
    if (!groups.length) return;
    const cursor=groups.map(c=>`${c.conversationId}:${syncedCursor(c.conversationId)}`).join(',');
    const result=await api('/api/groups/sync?cursors='+encodeURIComponent(cursor));
    for (const conversation of (result.conversations||[])) {
      for (const m of (conversation.messages||[])) rememberMessage(m);
      const id=Number(conversation.conversationId);
      const latest=Number(conversation.latestId || 0);
      if(latest>syncedCursor(id))state.syncCursors.set(id,latest);
    }
  }
  function catchUp() {
    if (state.catchUpPromise) return state.catchUpPromise;
    state.catchUpPromise=(async () => {
      const chats=await refreshConversations();
      for (const chat of chats.filter(c=>c.type==='private' && c.conversationId)) {
        try {await loadPrivateHistory(chat);} catch (e) {console.warn('Private history refresh:',e.message);}
      }
      await loadGroupSync(chats);
      renderList();renderChat();
    })();
    state.catchUpPromise=state.catchUpPromise.catch(e=>{toast(`Could not synchronize messages: ${errorText(e)}`);throw e;}).finally(()=>{state.catchUpPromise=null;});
    return state.catchUpPromise;
  }
  function receiveMessage(message) {
    const fresh=rememberMessage(message);
    if(!fresh)return;
    renderList();renderChat();
    const found=[...state.chats.values()].some(c=>Number(c.conversationId)===Number(message.conversationId));
    if(!found) catchUp().catch(()=>{});
  }
  async function senderAcknowledged(message) {
    const pending=state.pending.get(message.clientMessageId);
    const wasDraft=pending && state.chats.get(pending.key)?.type==='private' && !state.chats.get(pending.key)?.conversationId;
    rememberMessage(message);
    if(wasDraft) {
      const draft=state.chats.get(pending.key);
      const newKey=`p:${message.conversationId}`;
      state.chats.delete(pending.key);
      state.chats.set(newKey,{...draft,key:newKey,conversationId:Number(message.conversationId)});
      // Subsequent rapid messages may still be queued under the draft key.
      // Keep their pending bubbles visible after the conversation is created.
      for(const queued of state.pending.values()){
        if(queued.key===pending.key)queued.key=newKey;
      }
      if(state.selected===pending.key)state.selected=newKey;
    }
    renderList();renderChat();
    if(wasDraft)await refreshConversations().catch(()=>{});
  }
  function stopLive() {
    clearTimeout(state.reconnectTimer);state.reconnectTimer=null;
    state.activeConnect++;
    if (state.socket) {const ws=state.socket;state.socket=null;ws.onclose=null;ws.close();}
    if (state.events) {state.events.close();state.events=null;}
  }
  function openWebSocket() {
    if (state.sessionEnding) return;
    const generation=++state.activeConnect;
    const scheme=location.protocol==='https:'?'wss':'ws';
    const ws=new WebSocket(`${scheme}://${location.host}/ws/user`);
    state.socket=ws;
    setStatus('Connecting…');
    ws.onopen=()=>{if(generation!==state.activeConnect)return;setStatus('Authenticating…');};
    ws.onmessage=e=>{
      if(generation!==state.activeConnect)return;
      let data;
      try{data=JSON.parse(e.data);}catch{return;}
      if(data.type==='system.ready') {
        state.reconnectDelay=1000;setStatus('Connected',true);
        catchUp().catch(()=>{});
      } else if(data.type==='chat.message') receiveMessage(data.message);
      else if(data.type==='message.ack') senderAcknowledged(data.message).catch(()=>{});
      else if(data.type==='system.error') {
        toast(data.text || 'Message could not be sent');
        markPendingFailed();
      }
    };
    ws.onclose=e=>{
      if(generation!==state.activeConnect||state.sessionEnding)return;
      state.socket=null;
      setStatus('Reconnecting…');
      if(e.code===1008){location.replace('/login.html');return;}
      for (const p of state.pending.values()) p.failed=true;
      renderChat();
      state.reconnectTimer=setTimeout(openWebSocket,state.reconnectDelay);
      state.reconnectDelay=Math.min(state.reconnectDelay*2,12000);
    };
    ws.onerror=()=>{if(generation===state.activeConnect)setStatus('Connection issue…');};
  }
  function openSSE() {
    if (state.sessionEnding) return;
    const events=new EventSource('/events/user');
    state.events=events;
    setStatus('Connecting…');
    events.addEventListener('connected',()=>{setStatus('Connected',true);catchUp().catch(()=>{});});
    events.addEventListener('chat.message', e=>{
      try{receiveMessage(JSON.parse(e.data));}catch{console.warn('Invalid incoming SSE message');}
    });
    events.addEventListener('system.error',e=>{setStatus('Session error');toast(e.data||'SSE connection failed');});
    events.addEventListener('heartbeat',()=>{if(state.events===events)setStatus('Connected',true);});
    events.onerror=()=>{if(state.events===events)setStatus('Reconnecting…');};
  }
  function markPendingFailed() {
    const last=[...state.pending.values()].reverse().find(p=>!p.failed);
    if(last)last.failed=true;
    renderChat();
  }
  function submitMessage() {
    const chat=state.chats.get(state.selected);
    const input=$('messageInput');
    const text=input.value.trim();
    if(!chat || !text)return;
    if(text.length>2000){toast('Message exceeds the 2000-character limit');return;}
    const payload={text,clientMessageId:randomId()};
    if(chat.type==='group') {payload.groupId=chat.groupId;payload.type='group.send';}
    else {payload.recipientUserId=chat.otherUserId;payload.type='private.send';}
    const pending={...payload,key:chat.key,createdAt:Date.now(),failed:false};
    state.pending.set(pending.clientMessageId,pending);
    input.value='';input.style.height='';
    renderChat();
    sendPending(pending);
  }
  // HTTP POST + SSE: one ordered outbox per destination. Previously each rapid
  // submit created a concurrent fetch; later POSTs could reach SQL Server first.
  // Unlike a WebSocket stream, independently dispatched HTTP requests have no
  // guaranteed arrival order. Preserve the user's send order at the source.
  function outboxKey(pending) {
    return pending.type==='group.send' ? `group:${pending.groupId}` : `private:${pending.recipientUserId}`;
  }
  function enqueueHttpSend(pending) {
    const key=outboxKey(pending);
    if(!state.httpOutboxes.has(key))state.httpOutboxes.set(key,{items:[],running:false});
    const outbox=state.httpOutboxes.get(key);
    if(!pending.enqueued){outbox.items.push(pending);pending.enqueued=true;}
    // Retry only changes the failed head of the queue. Later messages cannot
    // overtake a failed request; the same clientMessageId makes retries safe.
    if(pending.failed)pending.failed=false;
    void drainHttpOutbox(key);
  }
  async function drainHttpOutbox(key) {
    const outbox=state.httpOutboxes.get(key);
    if(!outbox || outbox.running || state.sessionEnding)return;
    outbox.running=true;
    try {
      while(outbox.items.length && !state.sessionEnding) {
        const pending=outbox.items[0];
        if(pending.failed)break;
        pending.sending=true;
        renderChat();
        try {
          const endpoint=pending.type==='group.send'?'/api/groups/messages':'/api/private/messages';
          const data={text:pending.text,clientMessageId:pending.clientMessageId};
          if(pending.type==='group.send')data.groupId=pending.groupId;
          else data.recipientUserId=pending.recipientUserId;
          const result=await postForm(endpoint,data);
          if(!result.message || result.message.clientMessageId!==pending.clientMessageId)
            throw new Error('Unexpected server acknowledgment');
          await senderAcknowledged(result.message);
          outbox.items.shift();
          pending.enqueued=false;
        }catch(e){
          pending.failed=true;
          toast(`Message not sent: ${errorText(e)}. Retry to resume queued messages.`);
          break;
        }finally{
          pending.sending=false;
          renderChat();
        }
      }
    } finally {
      outbox.running=false;
      if(!outbox.items.length)state.httpOutboxes.delete(key);
    }
  }
  function sendPending(pending) {
    if(state.sessionEnding)return;
    if(state.mode==='sse'){enqueueHttpSend(pending);return;}
    pending.failed=false;
    if(!state.ready || !state.socket || state.socket.readyState!==WebSocket.OPEN){pending.failed=true;renderChat();toast('Reconnect before sending');return;}
    try{
      state.socket.send(JSON.stringify({type:pending.type,text:pending.text,clientMessageId:pending.clientMessageId,...(pending.type==='group.send'?{groupId:pending.groupId}:{recipientUserId:pending.recipientUserId})}));
    }catch(e){pending.failed=true;toast(errorText(e));}
    renderChat();
  }

  async function loadDirectory() {
    const term=$('userSearch').value.trim();
    const searchId=++state.directorySearchId;
    $('directoryHint').textContent='Searching registered users…';
    try {
      const data=await api('/api/users?q='+encodeURIComponent(term));
      if(searchId!==state.directorySearchId)return;
      state.directory=data.users||[];
      for(const user of state.directory)state.knownUsers.set(Number(user.userId),user);
      $('directoryHint').textContent=state.dialogMode==='group'?'Select group members, then create your group.':'Choose someone to start a private conversation.';
      renderDirectory();
    }catch(e){if(searchId===state.directorySearchId){$('directoryHint').textContent=errorText(e);renderDirectory();}}
  }
  function renderDirectory() {
    const container=$('directoryResults');const frag=document.createDocumentFragment();
    if(!state.directory.length){const empty=document.createElement('div');empty.className='list-empty';empty.textContent='No users found.';frag.append(empty);}
    for (const user of state.directory) {
      const btn=document.createElement('button');btn.type='button';btn.className='directory-user';
      const selected=state.selectedGroupMembers.has(Number(user.userId));
      if(selected)btn.classList.add('selected');
      btn.append(newAvatar(userName(user)));
      const info=document.createElement('div');info.className='info';
      const name=document.createElement('strong');name.textContent=userName(user);
      const username=document.createElement('small');username.textContent='@'+user.username;
      info.append(name,username);btn.append(info);
      const mark=document.createElement('span');mark.className='pick-mark';mark.textContent=state.dialogMode==='group'?(selected?'✓':'+'):'→';btn.append(mark);
      btn.onclick=()=>{
        if(state.dialogMode==='private') {
          closeDialog();
          const match=[...state.chats.values()].find(c=>c.type==='private' && c.otherUserId===Number(user.userId));
          const key=match?.key || `d:${user.userId}`;
          if(!match)state.chats.set(key,{key,type:'private',otherUserId:Number(user.userId),conversationId:null,name:userName(user),username:user.username});
          selectChat(key);
        } else {
          if(selected)state.selectedGroupMembers.delete(Number(user.userId));
          else state.selectedGroupMembers.add(Number(user.userId));
          renderDirectory();renderSelectedMembers();
        }
      };
      frag.append(btn);
    }
    container.replaceChildren(frag);
  }
  function renderSelectedMembers() {
    const box=$('selectedMembers');box.hidden=state.dialogMode!=='group';box.replaceChildren();
    for(const id of state.selectedGroupMembers) {
      const u=state.knownUsers.get(Number(id));
      const chip=document.createElement('span');chip.className='selection-chip';chip.textContent=userName(u)||`User ${id}`;box.append(chip);
    }
  }
  function setDialogMode(mode) {
    state.dialogMode=mode;state.selectedGroupMembers.clear();
    $('privateTab').classList.toggle('active',mode==='private');
    $('groupTab').classList.toggle('active',mode==='group');
    $('groupNameField').hidden=mode!=='group';
    $('createConversation').hidden=mode!=='group';
    $('dialogError').textContent='';renderDirectory();renderSelectedMembers();
    $('directoryHint').textContent=mode==='group'?'Select group members, then create your group.':'Choose a person to start a private chat.';
  }
  function closeDialog() {$('createDialog').close();}
  async function createGroup() {
    const name=$('groupName').value.trim();
    const members=[...state.selectedGroupMembers];
    if(!name || name.length>40){$('dialogError').textContent='Enter a group name (1–40 characters).';return;}
    if(!members.length){$('dialogError').textContent='Select at least one other user.';return;}
    const btn=$('createConversation');btn.disabled=true;$('dialogError').textContent='';
    try {
      const group=await postForm('/api/groups',{name,members:members.join(',')});
      closeDialog();
      await refreshConversations();
      selectChat(`g:${group.conversationId}`);
      toast(`Created group ${name}`);
    }catch(e){$('dialogError').textContent=errorText(e);}finally{btn.disabled=false;}
  }
  function bindUI() {
    $('newChat').onclick=()=>{$('createDialog').showModal();$('userSearch').value='';$('groupName').value='';setDialogMode('private');loadDirectory();};
    $('closeDialog').onclick=closeDialog;$('cancelDialog').onclick=closeDialog;
    $('privateTab').onclick=()=>setDialogMode('private');$('groupTab').onclick=()=>setDialogMode('group');
    $('createConversation').onclick=createGroup;
    $('userSearch').addEventListener('input',()=>{clearTimeout(state.directoryTimer);state.directoryTimer=setTimeout(loadDirectory,220);});
    $('searchChats').addEventListener('input',renderList);
    document.querySelectorAll('[data-filter]').forEach(btn=>btn.addEventListener('click',()=>{
      state.filter=btn.dataset.filter;
      document.querySelectorAll('[data-filter]').forEach(chip=>chip.classList.toggle('active',chip===btn));
      renderList();
    }));
    $('refreshChats').onclick=()=>catchUp().catch(()=>{});
    $('switchProtocol').onclick=()=>{stopLive();location.href='/protocol.html';};
    $('logout').onclick=async()=>{
      state.sessionEnding=true;stopLive();
      try{await api('/api/auth/logout',{method:'POST'});location.replace('/login.html');}
      catch(e){state.sessionEnding=false;toast(`Log out failed: ${errorText(e)}`);if(state.mode==='ws')openWebSocket();else openSSE();}
    };
    $('backToChats').onclick=()=>{
      state.selected=null;$('appBody').classList.remove('has-chat');renderList();renderChat();
    };
    $('composer').onsubmit=e=>{e.preventDefault();submitMessage();};
    $('messageInput').onkeydown=e=>{
      if(e.key==='Enter'&&!e.shiftKey&&!e.isComposing){e.preventDefault();submitMessage();}
    };
    $('messageInput').oninput=()=>{
      const input=$('messageInput');input.style.height='auto';input.style.height=Math.min(input.scrollHeight,140)+'px';
    };
    window.addEventListener('pagehide',()=>{state.sessionEnding=true;stopLive();clearInterval(state.periodicTimer);});
  }
  async function init() {
    if(!['ws','sse'].includes(state.mode)){location.replace('/protocol.html');return;}
    bindUI();
    $('protocolTag').textContent=state.mode==='ws'?'WebSocket':'HTTP + SSE';
    $('emptyModeNote').textContent=state.mode==='ws'?'You selected WebSocket communication.':'You selected HTTP POST + SSE communication.';
    try{
      const {user}=await api('/api/auth/me');
      state.me=user;
      $('selfName').textContent=user.displayName;
      $('selfUsername').textContent='@'+user.username;
      $('selfAvatar').textContent=initials(user.displayName);
      await catchUp();
      // Opening live first, then fetching missed IDs avoids the reconnect gap.
      if(state.mode==='ws')openWebSocket();else openSSE();
      state.periodicTimer=setInterval(()=>{if(!state.sessionEnding)catchUp().catch(()=>{});},20000);
    } catch(e) {
      toast(errorText(e));
      $('conversationList').textContent='Could not load your conversations. Check that SQL Server is running.';
      setStatus('Offline');
    }
  }
  init();
})();
