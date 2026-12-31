"""Run the gateway and pure network checks on a host JVM without Android services."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess
src=Path("src/dev/aiwolfie/alpineterm")
def between(text,start,end):
    a=text.index(start)
    return text[a:text.index(end,a)]
m=(src/"EgressManager.java").read_text()
w=(src/"WarpTunnel.java").read_text()
prefix="""package dev.aiwolfie.alpineterm;
import java.io.*;
import java.util.*;
import java.util.regex.*;
"""
manager=prefix+"class EgressManager {\n"+''.join(line+'\n' for line in m.splitlines() if 'String SESSION_PLACEHOLDER =' in line or 'String PROBE_PROMPT =' in line)
manager+=between(m,"enum Route {","Route route()")
manager+=between(m,"private static final Pattern WC_OK","interface Listener")
manager+=between(m,"static String resolveTemplate","private String activePoolLine")
manager+=between(m,"static boolean isQuotaText","private static boolean isOpenCodeHost")+"}"
warp=prefix+"class WarpTunnel {\n"+between(w,"private static final String[] ANYCAST_ENDPOINTS","private static WarpTunnel instance")
warp+=between(w,"static List<String> candidateEndpoints","static String[] probeTrace")
warp+=between(w,"static String[] parseTrace","static void saveTrace")+"}"
with TemporaryDirectory() as tmp:
    files=[]
    for name,content in [('WarpTunnel',warp),('EgressManager',manager)]:
        p=Path(tmp)/(name+'.java')
        p.write_text(content)
        files.append(p)
    subprocess.run(['javac','--release','11','-d',tmp,*files,src/'EgressProxy.java','tests/EgressTest.java'],check=True)
    subprocess.run(['java','-ea','-cp',tmp,'dev.aiwolfie.alpineterm.EgressTest'],check=True,timeout=25)
