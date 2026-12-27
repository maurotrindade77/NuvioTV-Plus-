"""Conta apenas categorias conhecidas em um TXT de diagnóstico local, sem divulgar nomes, URLs ou linhas.
Uso: python3 -B diagnosticos.py < sessao.txt
"""
from collections import Counter
import json
import re
import sys

def counts(stream):
    report={k: Counter() for k in ("analise","indisponivel","mantida","retorno","decisao","repeticao")}
    variables={
        "analise": ("SCENE ", "UNAVAILABLE CHECKING UNIQUE CHANGED NO_CLOCK NO_GROUP CONFLICT INCOMPLETE AMBIGUOUS SHORT_TAIL RISK CANCELLED EXPIRED BUDGET REFUSED VARIANT CHECKED KEEP LAPSED"),
        "indisponivel": ("SCENE UNAVAILABLE reason=", "SOURCE DESTINATION NOT_DIRECT_HLS HTTPS_REQUIRED OTHER_ORIGIN URL_PARAMETERS CUSTOM_REQUEST DELAY NO_PLAYER NO_ATTEMPT NO_OBSERVER NO_MANIFEST NO_CAPTURE LOW_BUFFER CONTEXT CONTEXT_CHANGED"),
        "mantida": ("SCENE KEEP reason=", "NO_CURRENT_OFFER PLAYER MODE ATTEMPT WINDOW CAPTURE CHANGED LOW_TIME"),
        "retorno": ("open=", "NONE STALE EXPIRED_BEFORE_OPEN READING CONFIRMED CANCELLED EXPIRED CHANGED MISMATCH INTERRUPTED PARTIAL REJECTED"),
        "decisao": ("SOURCE ", "REQUEST VERIFIED DEFAULT PRIOR_BOUNDARY USER_DELAY WINDOW_DELAY OVERRIDE"),
        "repeticao": ("REPEAT ", "AVAILABLE USER REJECTED"),
    }
    rules={k:re.compile(r'(?<!\w)'+re.escape(prefix)+'('+'|'.join(names.split())+r')(?!\w)')
           for k,(prefix,names) in variables.items()}
    for line in stream:
        for key,rule in rules.items():
            if key=="retorno" and "SOURCE HLS " not in line: continue
            for tag in rule.findall(line): report[key][tag]+=1
    return report

if __name__=="__main__":
    print(json.dumps(counts(sys.stdin),indent=2,sort_keys=True))
