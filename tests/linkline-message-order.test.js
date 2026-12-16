const {test} = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const path = require('node:path');
const source = fs.readFileSync(path.join(__dirname,'../frontend/chat.js'),'utf8');
const start = source.indexOf('  function outboxKey(pending) {');
const end = source.indexOf('\n  async function loadDirectory()', start);
assert.ok(start !== -1 && end > start);
const functions = source.slice(start,end) + '\nthis.enqueue=enqueueHttpSend;';
const wait = () => new Promise(resolve => setTimeout(resolve,0));

function createHarness(postForm) {
  const state = {mode:'sse',sessionEnding:false,httpOutboxes:new Map(), pending:new Map()};
  const acknowledgments=[];const errors=[];
  const context = {state,postForm,
    renderChat(){},
    errorText(error){return error?.message || String(error);},
    async senderAcknowledged(message){acknowledgments.push(message.clientMessageId);state.pending.delete(message.clientMessageId);},
    toast(text){errors.push(text)},
  };
  vm.runInNewContext(functions,context);
  function make(id,recipient=2) {
    const p={type:'private.send',recipientUserId:recipient,text:id,clientMessageId:id,key:`p:${recipient}`,createdAt:Date.now(),failed:false};
    state.pending.set(id,p);return p;
  }
  return {enqueue:context.enqueue,state,make,acknowledgments,errors};
}

test('rapid HTTP+SSE messages to the same recipient are posted one at a time in typing order', async () => {
  const submissions=[];let simultaneous=0,max=0;
  const h=createHarness(async (_route,data) => {
    simultaneous++;max=Math.max(max,simultaneous);
    submissions.push(data.clientMessageId);
    await new Promise(resolve=>setTimeout(resolve,8));
    simultaneous--;
    return {message:{clientMessageId:data.clientMessageId}};
  });
  for(let i=1;i<=8;i++) h.enqueue(h.make('message-'+i));
  for(let i=0;i<100 && h.acknowledgments.length<8;i++) await wait();
  assert.deepEqual(submissions,Array.from({length:8},(_,i)=>'message-'+(i+1)));
  assert.deepEqual(h.acknowledgments,submissions);
  assert.equal(max,1);
  assert.equal(h.state.httpOutboxes.size,0);
});

test('rapid group messages also use the same ordered HTTP outbox', async () => {
  const routes=[],ids=[];
  const h=createHarness(async (route,data)=>{
    routes.push(route);ids.push(data.clientMessageId);
    await new Promise(resolve=>setTimeout(resolve,3));
    return {message:{clientMessageId:data.clientMessageId}};
  });
  for(let i=1;i<=5;i++){
    const pending=h.make(`group-${i}`);
    pending.type='group.send';pending.groupId=10;
    h.enqueue(pending);
  }
  for(let i=0;i<70 && h.acknowledgments.length<5;i++)await wait();
  assert.deepEqual(ids,['group-1','group-2','group-3','group-4','group-5']);
  assert.ok(routes.every(route=>route==='/api/groups/messages'));
});

test('a failed request blocks its later messages until the same id is retried', async () => {
  const posts=[], attempts=new Map();
  const h=createHarness(async (_route,data)=>{
    posts.push(data.clientMessageId);
    attempts.set(data.clientMessageId,(attempts.get(data.clientMessageId)||0)+1);
    if(data.clientMessageId==='first' && attempts.get('first')===1)throw Error('temporary network outage');
    return {message:{clientMessageId:data.clientMessageId}};
  });
  const first=h.make('first');const second=h.make('second');
  h.enqueue(first);h.enqueue(second);
  for(let i=0;i<15;i++)await wait();
  assert.deepEqual(posts,['first']);
  assert.equal(first.failed,true);
  assert.equal(second.enqueued,true);
  h.enqueue(first);
  for(let i=0;i<20 && h.acknowledgments.length<2;i++) await wait();
  assert.deepEqual(posts,['first','first','second']);
  assert.deepEqual(h.acknowledgments,['first','second']);
});

test('messages for independent conversations are not incorrectly serialized together', async () => {
  const pendingResolvers=[];
  const h=createHarness((_route,data) => new Promise(resolve=>pendingResolvers.push(()=>resolve({message:{clientMessageId:data.clientMessageId}}))));
  h.enqueue(h.make('to-a',2));h.enqueue(h.make('to-b',3));
  await wait();
  assert.equal(pendingResolvers.length,2);
  pendingResolvers.forEach(resolve=>resolve());
  for(let i=0;i<10 && h.acknowledgments.length<2;i++)await wait();
  assert.equal(h.acknowledgments.length,2);
});

test('login provides metrics link and exact six purple palette values',()=>{
 const login=fs.readFileSync(path.join(__dirname,'../frontend/login.html'),'utf8');
 const css=fs.readFileSync(path.join(__dirname,'../frontend/chat.css'),'utf8');
 assert.match(login,/href="\/monitoring\.html"/);
 for(const c of ['#35005d','#2a0049','#1f0037','#150025','#0a0012','#000000'])assert.ok(css.includes(c));
});
