const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm'),assert=require('node:assert/strict');
const html=fs.readFileSync(path.join(__dirname,'../app/src/main/assets/ui.html'),'utf8');
const start=html.indexOf('function resultLinks('), end=html.indexOf('function chat()',start);
assert(start>=0&&end>start);
const calls=[];
const ctx=vm.createContext({
 URL, S:{memories:[],status:'ready'},C:{id:'current',messages:[]},speaking:'',
 el:(tag,props,...children)=>({tag,props,children}),md:()=>({tag:'md'}),call:(name,args)=>calls.push({name,args}),
 toast:()=>{},fix:()=>{}
});
vm.runInContext(html.slice(start,end),ctx);
function buttons(node){if(!node||typeof node!=='object')return [];return [...(node.tag==='button'?[node]:[]),...(node.children||[]).flatMap(buttons)]}
const show=(q,text,stopped=false)=>{
 ctx.C.messages=[{role:'user',text:q},{role:'assistant',text,time:12345,stopped}];
 return buttons(vm.runInContext('bubble(C.messages[1],1)',ctx));
};
const find=(bs,label)=>bs.find(b=>b.children.includes(label));
let bs=show('/자료검색 연구','열람: /자료열람 id:abc | 3\n열람: /자료열람 id:../abc | 1');
assert.equal(calls.length,0);
find(bs,'열람 · 조각 3').props.on();
assert.equal(JSON.stringify(calls.pop()),JSON.stringify({name:'source',args:{doc:'abc',chunk:2}}));
find(bs,'파일 저장').props.on();
assert.equal(JSON.stringify(calls.pop()),JSON.stringify({name:'exportAnswer',args:{chat:'current',index:1,time:12345}}));
bs=show('/통합검색 AI','원문: https://en.wikipedia.org/?curid=12\nDOI 원문 링크: https://doi.org/10.1000/x\n원문: https://doi.org.evil.test/a');
assert.equal(bs.filter(b=>String(b.children[0]).startsWith('원문 열기')).length,2);
assert.equal(calls.length,0);
find(bs,'원문 열기 · doi.org').props.on();
assert.equal(JSON.stringify(calls.pop()),JSON.stringify({name:'researchLink',args:{url:'https://doi.org/10.1000/x'}}));
bs=show('일반 질문','원문: https://doi.org/10.1000/x\n열람: /자료열람 id:abc | 3');
assert(!bs.some(b=>String(b.children[0]).startsWith('원문 열기')||String(b.children[0]).startsWith('열람 ·')));
bs=show('/자료검색 연구','열람: /자료열람 id:abc | 3',true);
assert(!find(bs,'파일 저장')&&!find(bs,'열람 · 조각 3'));
console.log('PASS: actual UI functions, explicit file export and result navigation (mock DOM/native bridge)');
