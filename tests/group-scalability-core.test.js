'use strict';
const assert = require('node:assert/strict');
const C = require('../frontend/group-scalability-core.js');
let checks=0;
function check(label, fn) {fn();checks++;console.log('PASS: '+label);}

check('20 messages / 200 ms accepted',()=>assert.deepEqual(C.validateSettings('run-012345abcdef',20,200),{runId:'run-012345abcdef',count:20,delay:200}));
check('bad run ID rejected',()=>assert.throws(()=>C.validateSettings('bad|id',20,200)));
check('negative or excessive messages rejected',()=>{for(const n of [-1,0,101])assert.throws(()=>C.validateSettings('run-012345abcdef',n,200));});
check('too-fast or excessive delay rejected',()=>{for(const d of [0,49,5001])assert.throws(()=>C.validateSettings('run-012345abcdef',20,d));});
const id='run-012345abcdef';const m=C.buildMessage(id,1,20,1765929600123,5);
check('unique message identity and timestamp embedded',()=>{assert.equal(m.clientMessageId,'gscale-run-012345abcdef-001');assert.equal(m.text,'GSCALE|run-012345abcdef|1|20|1765929600123|5');});
check('out-of-range sequence rejected',()=>assert.throws(()=>C.buildMessage(id,21,20,1765929600123,5)));
const event={conversationId:125,text:m.text,clientMessageId:m.clientMessageId,id:200};
check('parse matching group event',()=>assert.deepEqual(C.parseMessage(event,id,20,125),{seq:1,sentServerMs:1765929600123,senderClockRttMs:5}));
check('reject unrelated group',()=>assert.equal(C.parseMessage(event,id,20,126),null));
check('reject unrelated run',()=>assert.equal(C.parseMessage(event,'run-unrelated',20,125),null));
check('reject changed message id',()=>assert.equal(C.parseMessage({...event,clientMessageId:'other'},id,20,125),null));
check('reject invalid timestamp',()=>assert.equal(C.parseMessage({...event,text:m.text.replace('1765929600123','oops')},id,20,125),null));
check('reject changed expected message count',()=>assert.equal(C.parseMessage(event,id,19,125),null));
check('latency statistics contain median and P95',()=>{const x=C.summarizeLatencies([10,20,40,50,30]);assert.equal(x.averageMs,30);assert.equal(x.medianMs,30);assert.equal(x.p95Ms,50);assert.equal(x.minMs,10);assert.equal(x.maxMs,50);});
check('empty latency summary is null',()=>assert.equal(C.summarizeLatencies([]),null));
check('CSV quotes are escaped',()=>{const text=C.toCsv([{name:'a,"b"',id:1}],['name','id']);assert.equal(text,'"name","id"\r\n"a,""b""","1"\r\n');});
console.log(`PASS: ${checks} group scalability test helper checks`);
