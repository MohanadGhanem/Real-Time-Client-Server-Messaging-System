const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const root = path.resolve(__dirname, '..');
const text = filename => fs.readFileSync(path.join(root, filename), 'utf8');

test('all three screens and JS/CSS are actually exposed by the Java server', () => {
  const routes = text('src/csen503/http/HttpApi.java');
  for (const page of ['login.html','protocol.html','chat.html','chat.js','auth.js','chat.css']) {
    assert.match(routes, new RegExp('"/'+page.replace('.', '\\.')+'"'));
    assert.ok(fs.existsSync(path.join(root,'frontend',page)));
  }
  assert.match(routes, /config\.routes\.get\("\/".*login\.html/);
});

test('directory search is authenticated and registered with the application', () => {
  const main = text('src/csen503/Main.java');
  const users = text('src/csen503/http/UserDirectoryHttpApi.java');
  assert.match(main, /new UserDirectoryHttpApi\(auth\)\.register\(config\)/);
  assert.match(users, /AuthenticatedRequest\.require\(/);
  assert.match(users, /config\.routes\.get\("\/api\/users"/);
  assert.doesNotMatch(users, /password_hash\s*,/);
});

test('frontend uses the authenticated routes and recovers lost messages', () => {
  const app = text('frontend/chat.js');
  for (const endpoint of ['/ws/user','/events/user','/api/groups/sync','/api/private/conversations','/api/groups/messages','/api/private/messages']) {
    assert.ok(app.includes(endpoint), `Missing ${endpoint}`);
  }
  assert.match(app, /message\.ack/);
  assert.match(app, /chat\.message/);
  assert.match(app, /syncCursors\.set/);
  assert.match(app, /private\.send/);
  assert.match(app, /group\.send/);
});

test('no unwanted WhatsApp nav, call, archive, or profile controls are included', () => {
  const html=text('frontend/chat.html');
  for(const forbidden of ['Call contact', 'Archived', 'Profile page','callButton','archiveButton','profilePage']) {
    assert.ok(!html.includes(forbidden));
  }
  for(const color of ['#35005d','#2a0049','#1f0037','#150025','#0a0012','#000000']) {
    assert.ok(text('frontend/chat.css').includes(color));
  }
});


test('entry screens have a single centered card and no decorative side panel', () => {
  const login = text('frontend/login.html');
  const protocol = text('frontend/protocol.html');
  const css = text('frontend/chat.css');
  assert.match(login, /class="entry-shell"/);
  assert.doesNotMatch(login, /entry-intro|mock-bubbles/);
  assert.match(protocol, /class="mode-shell"/);
  assert.doesNotMatch(protocol, /mode-top|id="signOut"/);
  assert.match(css, /\.entry-body\s*\{[^}]*place-items:center/);
  assert.match(login, /id="confirmPassword"/);
});
