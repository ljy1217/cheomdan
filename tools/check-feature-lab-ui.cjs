const { chromium } = require('playwright');
const path=require('path');
(async()=>{
 const b=await chromium.launch({executablePath:process.env.CHEOMDAN_TEST_CHROMIUM || undefined,headless:true,args:['--no-sandbox']});
 const p=await b.newPage({viewport:{width:412,height:915},deviceScaleFactor:2});
 const errors=[];p.on('pageerror',e=>errors.push(e.message));
 await p.goto('file://'+path.resolve(__dirname,'../app/src/main/assets/ui.html'));
 await p.evaluate(()=>{
   window.__calls=[];
   const c=new MessageChannel();
   c.port2.onmessage=e=>window.__calls.push(JSON.parse(e.data));
   c.port2.start();
   window.dispatchEvent(new MessageEvent('message',{data:'cheomdan-native-v1',ports:[c.port1]}));
   UI.on({type:'state',status:'none',detail:'',owner:'',room:0,memories:[],docs:[],chats:[],unknowns:[],topics:['보안','프로그램','반도체'],dailyOn:false,part:-1,report:null,collectionReport:null,dailyArticles:[],quiz:[]});
   UI.on({type:'chat',id:'fixture',messages:[]});
 });
 await p.getByRole('button',{name:'기능 시험실 (두뇌 없이 사용)'}).click();
 await p.locator('.lab-card').first().waitFor();
 // Screenshot of actual source UI, no claims about native Android or real data.
 // User-created doc fixture only for exercising the actual DOM routing.
 await p.evaluate(()=>UI.on({type:'state',status:'none',detail:'',owner:'',room:0,memories:[],docs:[{id:'fixture-doc',name:'test.txt',room:0,daily:false}],chats:[],unknowns:[],topics:['보안'],dailyOn:false,part:-1,report:null,collectionReport:null,dailyArticles:[],quiz:[]}));
 const reopen=()=>p.evaluate(()=>open_('lab'));
 await p.locator('#klabdoc').selectOption('fixture-doc');
 await p.locator('#klabkeyword').fill('양자');
 await p.getByRole('button',{name:'파일 분석',exact:true}).click();
 await reopen();await p.getByRole('button',{name:'코드 실행',exact:true}).click();
 await reopen();await p.locator('#klabsearch').fill('양자컴퓨터');await p.getByRole('button',{name:'통합 검색',exact:true}).click();
 await reopen();await p.locator('#klabwhen').fill('2027-01-01T09:00');await p.locator('#klabtitle').fill('시험');await p.getByRole('button',{name:'예약 등록',exact:true}).click();
 await reopen();await p.getByRole('button',{name:'자료 수집',exact:true}).click();
 await p.waitForTimeout(150);
 const calls=await p.evaluate(()=>window.__calls.filter(x=>x.name==='labAction').map(x=>x.args));
 const expected=['analysis','script','search','remind','collect'];
 if(JSON.stringify(calls.map(x=>x.action))!==JSON.stringify(expected)||calls[0].value!=='fixture-doc'||calls[0].extra!=='양자'||calls[3].value!=='2027-01-01 09:00'||errors.length)throw Error(JSON.stringify({calls,errors}));
 console.log('PASS actual HTML screen: 5 UI routes and structured payloads (test-only native port)',JSON.stringify(calls));
 await b.close();
})().catch(e=>{console.error(e);process.exit(1)});
