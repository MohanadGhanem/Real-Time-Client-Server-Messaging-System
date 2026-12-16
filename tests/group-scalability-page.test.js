/* Browser interaction smoke test with fake WebSocket/SSE connections and same-origin APIs.
 * No SQL Server required. Real SQL/phone verification remains a manual step. */
'use strict';
const assert=require('node:assert/strict');
const fs=require('node:fs');
const vm=require('node:vm');
const crypto=require('node:crypto');
const C=require('../frontend/group-scalability-core.js');
const html=fs.readFileSync(require('node:path').join(__dirname,'../frontend/group-scalability-test.html'),'utf8');
const source=html.split('<script>')[1].split('</script>')[0];
if(!source.includes('group.send'))throw Error('Benchmark send logic missing');

class El {
  constructor(id){this.id=id;this.value='';this.disabled=false;this.hidden=false;this.textContent='';this.children=[];this.listeners={};}
  append(x){this.children.push(x);if(this.id==='group'&&!this.value)this.value=String(x.value);}
  appendChild(x){this.children.push(x);return x;}
  replaceChildren(){this.children=[];this.value='';}
  addEventListener(event,fn){this.listeners[event]=fn;}
  click(){if(this.onclick)return this.onclick();}
  set innerHTML(text){this.textContent=text;this.children=[];}
}

class Bus {
  constructor(){this.ws=[];this.es=[];this.saved=[];this.next=1;}
  broadcast(from,req){
    const m={id:this.next++,conversationId:500,senderUserId:from, sender:'Tester',text:req.text,clientMessageId:req.clientMessageId,createdAt:new Date().toISOString()};
    this.saved.push(m);
    for(const ws of this.ws.filter(s=>s.owner!==from&&s.readyState===1))setTimeout(()=>ws.onmessage?.({data:JSON.stringify({type:'chat.message',message:m})}),0);
    for(const es of this.es.filter(e=>e.owner!==from&&!e.closed))setTimeout(()=>es.emit('chat.message',{data:JSON.stringify(m)}),0);
    return m;
  }
}
const wait=ms=>new Promise(resolve=>setTimeout(resolve,ms));
function makeBrowser(bus,userId){
  const ids='identity loginPanel username password refresh group groupDetail protocol role runId count interval newRun arm send stop disarm status summary events exportCsv exportJson copySummary login';
  const dom=Object.fromEntries(ids.split(' ').map(id=>[id,new El(id)]));
  dom.protocol.value='ws';dom.role.value='receiver';dom.count.value='3';dom.interval.value='50';
  const user={userId,username:'tester'+userId,displayName:'Tester'+userId};
  const group={id:5,name:'Test group',conversationId:500,members:[1,2,3]};
  const document={getElementById:id=>dom[id]||new El(id),createElement:tag=>new El(tag),body:{append(){}}};
  class WS {
    constructor(){this.owner=userId;this.readyState=0;bus.ws.push(this);setTimeout(()=>{this.readyState=1;this.onopen?.();this.onmessage?.({data:JSON.stringify({type:'system.ready',userId})});},0);}
    send(s){const req=JSON.parse(s);const m=bus.broadcast(this.owner,req);setTimeout(()=>this.onmessage?.({data:JSON.stringify({type:'message.ack',kind:'group',message:m,duplicate:false})}),0);}
    close(){this.readyState=3;bus.ws=bus.ws.filter(x=>x!==this);this.onclose?.();}
  }
  WS.OPEN=1;
  class ES {
    constructor(){this.owner=userId;this.closed=false;this.listeners={};bus.es.push(this);setTimeout(()=>this.emit('connected',{data:'ok'}),0);}
    addEventListener(k,fn){this.listeners[k]=fn;}
    emit(k,d){if(!this.closed)this.listeners[k]?.(d);}
    close(){this.closed=true;}
  }
  async function fetch(path,opts={}){
    if(path==='/api/auth/me')return {ok:true,async json(){return {user}}};
    if(path==='/api/groups')return {ok:true,async json(){return {groups:[group]}}};
    if(path==='/api/benchmark/clock')return {ok:true,async json(){return {serverEpochMs:Date.now()}}};
    if(path==='/api/groups/messages'){
      const data=new URLSearchParams(opts.body);const msg=bus.broadcast(userId,{text:data.get('text'),clientMessageId:data.get('clientMessageId')});
      return {ok:true,async text(){return JSON.stringify({saved:true,duplicate:false,message:msg})}};
    }
    throw Error('Unexpected URL: '+path);
  }
  const ctx=vm.createContext({document,location:{protocol:'http:',host:'localhost:8080',search:''},window:{addEventListener(){}},navigator:{clipboard:{writeText:async()=>{}}},crypto:crypto.webcrypto,fetch,WebSocket:WS,EventSource:ES,GroupScaleCore:C,console,setTimeout,clearTimeout,Date,performance,TextEncoder,URL,URLSearchParams,Blob,Number,Math,Array,Map,Set,Object,JSON,Promise,Error,globalThis:null});
  ctx.globalThis=ctx;
  vm.runInContext(source,ctx,{filename:'group-scalability-test.html'});
  return {dom,ctx};
}
async function run(protocol){
  const bus=new Bus();const devices=[makeBrowser(bus,1),makeBrowser(bus,2),makeBrowser(bus,3)];
  await wait(15);
  assert.equal(devices[0].dom.group.value,'5');
  for(const [i,b] of devices.entries()){
    b.dom.protocol.value=protocol;b.dom.role.value=i===0?'sender':'receiver';b.dom.runId.value='run-012345abcdef';
  }
  for(const b of devices.slice(1))await b.dom.arm.click();
  await devices[0].dom.arm.click();
  await devices[0].dom.send.click();
  await wait(80);
  assert.equal(bus.saved.length,3,protocol+': 3 real-path messages submitted');
  for(const receiver of devices.slice(1)){
    const r=vm.runInContext('report()',receiver.ctx);
    assert.equal(r.uniqueReceivedCount,3,protocol+': each intended user gets exactly 3');
    assert.equal(r.missingSequences.length,0);
    assert.equal(r.duplicates,0);
    assert.equal(r.estimatedLatency.count,3);
  }
  const sender=vm.runInContext('report()',devices[0].ctx);
  assert.equal(sender.sentCount,3);
  assert.equal(sender.ackCount,3);
  assert.equal(sender.sendFailures,0);
  for(const browser of devices)await browser.dom.disarm.click();
  assert.ok(devices[1].dom.summary.textContent.includes('previous run can still be exported'));
  console.log('PASS: '+protocol+' automated send, 2 receiving users, all 3 messages, timestamps, ACKs, and export after disconnect');
}
(async()=>{await run('ws');await run('sse');})().catch(e=>{console.error(e);process.exitCode=1;});
