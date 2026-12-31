// Local, filtered stdio bridge. Only publish the selected package inspection tools.
const {spawn}=require('node:child_process');
const {createInterface}=require('node:readline');
const groups={
  android:['inspect_android_package','decode_android_resources'],
  builds:['identify_flutter_build','inspect_maven_gradle_metadata'],
  native:['inspect_elf_notes','inspect_elf_dependencies','inspect_elf_debug_link']
};
const check=process.argv.includes('--check');
const allowed=new Set((process.env.REA_GROUPS||'android').split(',').flatMap(g=>groups[g]||[]));
const compact=process.env.REA_MODE==='lazy';
const child=spawn('rea',['mcp'],{stdio:['pipe','pipe','inherit']});
let ready=false, tools=[];
const pending=new Map();
const send=m=>child.stdin.write(JSON.stringify({jsonrpc:'2.0',...m})+'\n');
const output=m=>process.stdout.write(JSON.stringify({jsonrpc:'2.0',...m})+'\n');
const fail=reason=>{console.error(reason);child.kill();process.exitCode=1;process.stdin.destroy()};
child.on('error',e=>fail(e.message));
child.stdin.on('error',e=>fail(e.message));
child.on('exit',code=>{if(!ready||code)process.exitCode=1;process.stdin.destroy()});
process.on('SIGTERM',()=>{child.kill();process.exit()});
const deadline=check&&setTimeout(()=>fail('REA did not return its tool list within 45 seconds.'),45000);
const lookup=[
 {name:'rea_tools',description:'List available REA inspection tools.',inputSchema:{type:'object'}},
 {name:'rea_info',description:'Read the input schema of one inspection tool.',inputSchema:{type:'object',properties:{name:{type:'string'}},required:['name']}},
 {name:'rea_inspect',description:'Run a selected REA inspection tool.',inputSchema:{type:'object',properties:{name:{type:'string'},arguments:{type:'object'}},required:['name','arguments']}}
];
function request(m){
  const {id,method,params={}}=m;
  if(method==='initialize'||method==='notifications/initialized'||method==='ping')return send(m);
  if(method==='tools/list'){pending.set(id,true);return send(m)}
  if(id==null)return;
  const result=data=>output({id,result:{content:[{type:'text',text:JSON.stringify(data)}]}});
  if(method==='tools/call'&&ready){
    const args=params.arguments||{};
    if(compact&&params.name==='rea_tools')return result(tools.map(t=>t.name));
    const name=compact?args.name:params.name;
    const tool=tools.find(t=>t.name===name);
    if(tool&&compact&&params.name==='rea_info')return result(tool);
    if(tool&&(!compact||params.name==='rea_inspect'))
      return send({id,method,params:{name,arguments:compact?args.arguments:args}});
  }
  output({id,error:{code:-32601,message:'Unavailable in this REA profile'}});
}
createInterface({input:child.stdout}).on('line',line=>{
  let m;try{m=JSON.parse(line)}catch{return}
  if(check&&m.id===1){
    if(m.error)return fail(m.error.message);
    send({method:'notifications/initialized'});
    return request({id:2,method:'tools/list'});
  }
  if(pending.delete(m.id)){
    if(!Array.isArray(m.result?.tools))return fail('Invalid REA tool list');
    tools=m.result.tools.filter(t=>allowed.has(t.name));
    if(!tools.length)return fail('No selected inspection tools found');
    clearTimeout(deadline);
    ready=true;
    if(check){console.log('Verified '+tools.length+' tools\n'+tools.map(t=>t.name).join('\n'));child.stdin.end();child.kill();return}
    m.result={tools:compact?lookup:tools};
  }
  if(!check)output(m);
});
if(check)request({id:1,method:'initialize',params:{protocolVersion:'2025-06-18',capabilities:{},clientInfo:{name:'AlpineTerm',version:'1'}}});
else createInterface({input:process.stdin}).on('line',line=>{
  try{request(JSON.parse(line))}catch{output({id:null,error:{code:-32700,message:'Invalid message'}})}
}).on('close',()=>child.kill());
