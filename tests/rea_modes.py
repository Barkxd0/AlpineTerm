import json,subprocess,os
for mode in ['lazy','direct']:
 p=subprocess.Popen(['node','online/rea-bridge.cjs'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True,env=dict(os.environ,REA_GROUPS='android',REA_MODE=mode))
 def call(i,method,params={}):
  m=dict(jsonrpc='2.0',method=method,params=params)
  if i:m['id']=i
  print(json.dumps(m),file=p.stdin,flush=True)
  if i:
   while True:
    x=json.loads(p.stdout.readline())
    if x.get('id')==i:return x
 try:
  assert 'result' in call(1,'initialize',dict(protocolVersion='2025-06-18',clientInfo=dict(name='test',version='1'),capabilities={}))
  call(None,'notifications/initialized')
  tools=call(2,'tools/list')['result']['tools']
  assert {t['name'] for t in tools}==({'rea_tools','rea_info','rea_inspect'} if mode=='lazy' else {'decode_android_resources','inspect_android_package'})
  if mode=='lazy':
   assert 'inspect_android_package' in str(call(3,'tools/call',dict(name='rea_tools',arguments={}))['result'])
   assert 'inputSchema' in str(call(4,'tools/call',dict(name='rea_info',arguments={'name':'inspect_android_package'}))['result'])
  assert 'error' in call(5,'tools/call',dict(name='inspect_elf_notes',arguments={}))
  assert 'error' in call(6,'tools/call',dict(name='rea_inspect',arguments={'name':'inspect_elf_notes','arguments':{}}))
  print(mode,'passed')
 finally:
  p.stdin.close()
  p.wait(timeout=8)
