/* Demo mode: a made-up household (Sam, Jo and their little one Mia). Nothing syncs, nothing is saved after the tab closes. */
window.BUDGET_DEMO=true;
(function(){
  // never talk to GitHub in the demo
  const f=window.fetch.bind(window);window.fetch=(u,o)=>/github/.test(String(u&&u.url||u))?Promise.reject(new Error("Demo: nothing syncs")):f(u,o);
  const S=window.sessionStorage;if(S.getItem("budget_demo_seeded"))return;
  const pad=n=>String(n).padStart(2,"0");const iso=d=>`${d.getFullYear()}-${pad(d.getMonth()+1)}-${pad(d.getDate())}`;
  const today=new Date();today.setHours(12,0,0,0);const T=iso(today);const add=(d,n)=>{const x=new Date(d);x.setDate(x.getDate()+n);return x;};
  let n=0;const id=p=>p+"_"+(++n).toString(36);
  const pays=[];const start=add(today,-24),end=add(today,80);
  const monthly=(day,name,income,who)=>{for(let m=-1;m<=3;m++){const d=new Date(today.getFullYear(),today.getMonth()+m,day,12);if(d>=start&&d<=end)pays.push({date:iso(d),name,income,who});}};
  monthly(28,"Sam's wages",1650,"Sam");monthly(15,"Jo's wages",1120,"Jo");monthly(9,"Universal Credit",420,"Joint");
  for(let d=add(today,-((today.getDay()+6)%7)-21);d<=end;d=add(d,28))if(d>=start)pays.push({date:iso(d),name:"Child Benefit",income:102.4,who:"Joint"});
  pays.sort((a,b)=>a.date.localeCompare(b.date));
  const E=(label,amount,extra)=>Object.assign({id:id("ex"),label,amount,done:false},extra||{});
  let wk=1;const paydays=pays.map(p=>{const ex=[];
    if(p.name==="Sam's wages"){ex.push(E("Rent",850,{cat:"home",acc:"acc_joint_starling"}),E("Council Tax",142,{cat:"home"}),E("Electric and Gas",110,{cat:"energy",carry:true}),E("Sam phone",22,{cat:"phone",who:"Sam"}),E("Internet",30,{cat:"phone"}),E("Save for Holiday",60,{cat:"save"}),E(`Food, week ${wk++}`,95,{cat:"food",carry:true}));}
    if(p.name==="Jo's wages"){ex.push(E(`Food, week ${wk++}`,95,{cat:"food",carry:true}),E("Jo phone",18,{cat:"phone",who:"Jo"}),E("Netflix",10.99,{cat:"subs"}),E("Gym",24,{cat:"personal",who:"Jo"}),E("Savings",50,{cat:"save"}),E("Mia's swimming",28,{cat:"family"}));}
    if(p.name==="Universal Credit"){ex.push(E(`Food, week ${wk++}`,95,{cat:"food",carry:true}),E("Water",38,{cat:"home"}),E("TV licence",14.5,{cat:"home"}),E("Bus passes",80,{cat:"transport"}));}
    if(p.name==="Child Benefit"){ex.push(E(`Food, week ${wk++}`,60,{cat:"food",carry:true}),E("Nappies & wipes",25,{cat:"family"}));}
    return {id:id("pd"),month:p.date.slice(0,7),date:p.date,name:p.name,income:p.income,expenses:ex};});
  // a Clearpay purchase part-way through, and one to buy later
  const past=paydays.filter(p=>p.date<=T),future=paydays.filter(p=>p.date>T);
  // each payment on the last payday before it's taken (every 2 weeks from buying)
  const by=d=>{let r=null;paydays.forEach(p=>{if(p.date<=d&&!/Child Benefit/.test(p.name)||p.date<=d&&!r)r=p;});return r;};
  const plan=(name,buy,amts)=>amts.forEach((a,i)=>{const due=iso(add(new Date(buy.date+"T12:00"),14*i));const p=i===0?buy:by(due);p&&p.expenses.push(E(`${name} ${i+1}/4${/Zilch/.test(name)&&i===0?" (incl. £3.75 fee)":""}`,a,{cat:"bnpl"}));});
  plan("Headphones - Clearpay",past[past.length-2]||past[0],[20,20,20,20]);
  plan("Pram - Zilch",future[2],[33.75,30,30,30]);
  // everything on a payday that's been is paid, except this week's food
  paydays.forEach(p=>{if(p.date<=T)p.expenses.forEach(e=>{if(/^Food/.test(e.label)&&p===past[past.length-1])return;   // this week's food is still to spend
    e.done=true;e.paidAt=new Date(p.date+"T12:00").getTime();if(/^Food/.test(e.label))e.carriedLeft=0;});});
  const now=Date.now();
  const bank=[["acc_matt_starling",412.35],["acc_sev_monzo",188.2],["acc_joint_starling",903.5],["acc_matt_monzo",24.1],["acc_sev_starling",12],["acc_joint_monzo",0],["acc_umay_revolut",350],["acc_baby_revolut",120],["acc_bday_starling",45]].map(([a,v])=>({id:a,amount:v,at:now-3600e3,by:"Sam"}));
  // a month of balance updates so Insights has something to draw
  // balances that add up: going back in time, take off each payday's money in and put back what was paid from it
  const net=since=>paydays.filter(p=>p.date>since&&p.date<=T).reduce((a,p)=>a+p.income-p.expenses.filter(e=>e.done).reduce((b,e)=>b+(e.actual!==undefined?e.actual:e.amount),0),0);
  const bankLog=[];bank.forEach(r=>{for(let d=30;d>=1;d-=3){const at=now-d*86400e3;const since=iso(new Date(at));let v=r.amount;
      if(r.id==="acc_joint_starling")v=Math.round((r.amount-net(since))*100)/100;   // the joint account is where the money comes and goes
      bankLog.push({id:id("bl"),acc:r.id,amount:v,at,by:d%2?"Sam":"Jo"});}
    bankLog.push({id:id("bl"),acc:r.id,amount:r.amount,at:r.at,by:"Sam"});});
  const state={schemaVersion:2,paydays,goals:[{id:"g1",name:"Summer holiday",target:600,keywords:["holiday"],custom:true,expenseIds:[],excludeIds:[]},{id:"g2",name:"Rainy day fund",target:1000,keywords:["savings"],custom:true,expenseIds:[],excludeIds:[]}],
    recurring:[],activity:[{id:"a2",at:now-86400e3,who:"Sam",text:"Ticked Rent"}],balance:null,bankLog,shops:[],bank,
    bnplLimits:[{id:"clearpay",limit:550,available:470,at:now,by:"Sam",v:2},{id:"zilch",limit:240,available:240,at:now,by:"Sam",v:2}],loans:[],reviews:[]};
  S.setItem("matt_sev_budget_2026_2027_m3_v28_6",JSON.stringify(state));
  S.setItem("budget_settings_v2",JSON.stringify({who:"Sam",theme:"system",colours:"budget",autoSync:false,askedNotif:true,bankCheck:false,reminders:false}));
  ["budget_asked_limits","budget_who_asked","budget_demo_seeded"].forEach(k=>S.setItem(k,"1"));S.setItem("budget_wn_read","99");
})();
