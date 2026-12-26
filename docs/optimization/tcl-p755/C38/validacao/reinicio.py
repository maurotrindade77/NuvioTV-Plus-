from pathlib import Path
import json,sys,runpy
verify=runpy.run_path(str(Path(__file__).with_name("conferir-testes.py")))["migration"]
queue_test="--fila" in sys.argv[2:]
revision=("6cdcd2a5188aeb34283245cb11161c04c2559bb3" if queue_test else
          "205a830a2f65d0028758b182fef3280198244458")
run=52013814902 if queue_test else 52010807261
output=[]
for root in sorted(Path(sys.argv[1]).glob('tcl-upgrade-*')):
    _,_,policy,state=root.name.split('-')
    checked=verify(root.parent,policy,state,revision)
    folder=root/'upgrade'/(state+'-restart')
    samples=[line.split() for line in (folder/'readiness.tsv').read_text().splitlines()]
    boot=json.loads((folder/'restart.json').read_text())
    assert len(samples)>=2 and samples[-1][1:]==samples[-2][1:] and samples[-1][1]=='ready'
    assert boot['passed'] and boot['same_boot'] and boot['announced'] and boot['exit_reason']=='NONE'
    items=boot['events_ms_pid']
    def point(tag):
        row,=[x for x in items if x[-1]==tag]
        return row[:2]
    start,end=point('START')[0],point('END')[0]
    stop=point('STOP')[0]
    # Android can initialize the package during boot in an earlier process.
    early = [r[1] for r in items if r[2]=='APP' and r[0]<stop]
    items = [r for r in items if start<=r[0]<=end]
    assert point('TEST')[1] not in early
    steps={}
    for tag in ['ATTACH','LISTENER','APP','TEST']:
        stamp,pid=point(tag)
        assert start<=stamp<=end and pid==point('TEST')[1]
        steps[tag]=stamp-start
    assert list(steps.values())==sorted(steps.values())
    assert stop < start < end
    output.append(dict(policy=policy,enabled=state=='true',confirmed_ms=int(samples[-1][0]),steps_ms=steps,
                  finished_ms=end-start,same_process=True, previous_app_markers=len(early),exit_reason=boot['exit_reason']))
    assert output[-1]['confirmed_ms']==checked['readiness_ms']
    output[-1].update(run=run,revision=revision)
    if queue_test:
        queue=json.loads((folder/'broadcasts.json').read_text())
        assert queue['idle'] and 0 < queue['elapsed_ms'] <= 60000
        output[-1].update(queue_ms=queue['elapsed_ms'])
assert len(output)==6
print(json.dumps(output,indent=2))
