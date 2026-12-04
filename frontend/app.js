// Step 1 only: send using HTTP POST and check new messages using HTTP GET.
// WebSocket and SSE will replace polling during later milestones.
const nameInput = document.querySelector('#username');
const messageInput = document.querySelector('#message');
const chatLog = document.querySelector('#chat-log');
const form = document.querySelector('#compose-form');
const sendButton = document.querySelector('#send-button');
const statusEl = document.querySelector('#connection');
const statusText = document.querySelector('#connection-text');
const errorEl = document.querySelector('#error');

nameInput.value = localStorage.getItem('csen503-demo-name') || '';
nameInput.addEventListener('change', () => {
  localStorage.setItem('csen503-demo-name', nameInput.value.trim());
  refreshMessages();
});

function setStatus(online) {
  statusEl.classList.toggle('online', online);
  statusEl.classList.toggle('offline', !online);
  statusText.textContent = online ? 'Connected' : 'Disconnected';
}
function showError(message) {
  errorEl.hidden = !message;
  errorEl.textContent = message || '';
}

function renderMessages(messages) {
  const nearBottom = chatLog.scrollTop + chatLog.clientHeight >= chatLog.scrollHeight - 90;
  chatLog.replaceChildren();
  if (!messages.length) {
    const empty = document.createElement('div');
    empty.className = 'empty-state';
    const symbol = document.createElement('div');
    symbol.className = 'empty-symbol';
    symbol.textContent = '✳';
    const title = document.createElement('strong');
    title.textContent = 'No messages yet';
    const description = document.createElement('p');
    description.textContent = 'Send the first message below. Everyone connected to this server will see it.';
    empty.append(symbol, title, description);
    chatLog.append(empty);
    return;
  }
  for (const msg of messages) {
    const mine = nameInput.value.trim() && msg.sender === nameInput.value.trim();
    const container = document.createElement('article');
    container.className = `msg${mine ? ' mine' : ''}`;
    const sender = document.createElement('span');
    sender.className = 'who';
    sender.textContent = msg.sender;
    const bubble = document.createElement('div');
    bubble.className = 'bubble';
    bubble.textContent = msg.text;  // Safer than innerHTML for user-provided text.
    const time = document.createElement('time');
    time.dateTime = msg.createdAt;
    const date = new Date(msg.createdAt);
    time.textContent = Number.isNaN(date.getTime()) ? '' : date.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
    container.append(sender, bubble, time);
    chatLog.append(container);
  }
  if (nearBottom) chatLog.scrollTop = chatLog.scrollHeight;
}

let loading = false;
async function refreshMessages() {
  if (loading) return;
  loading = true;
  try {
    const response = await fetch('/api/messages', { cache: 'no-store' });
    if (!response.ok) throw new Error('Server returned ' + response.status);
    const data = await response.json();
    renderMessages(data.messages || []);
    setStatus(true);
    showError('');
  } catch (error) {
    setStatus(false);
    showError('Cannot reach Java server. Check that it is running and the phone is on the same Wi-Fi.');
  } finally {
    loading = false;
  }
}

form.addEventListener('submit', async event => {
  event.preventDefault();
  const sender = nameInput.value.trim();
  const text = messageInput.value.trim();
  if (!sender) { showError('Enter your name first.'); nameInput.focus(); return; }
  if (!text) return;
  localStorage.setItem('csen503-demo-name', sender);
  sendButton.disabled = true;
  try {
    const response = await fetch('/api/messages', {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded; charset=UTF-8' },
      body: new URLSearchParams({ sender, text })
    });
    if (!response.ok) throw new Error(await response.text());
    messageInput.value = '';
    showError('');
    await refreshMessages();
  } catch (error) {
    showError('Could not send message: ' + error.message);
  } finally {
    sendButton.disabled = false;
    messageInput.focus();
  }
});

refreshMessages();
setInterval(refreshMessages, 1200);
