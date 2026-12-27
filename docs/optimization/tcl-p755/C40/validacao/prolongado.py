"""Controles prolongados com o relógio de conteúdo conhecido apenas pelo gerador."""
from pathlib import Path
import json
import sys
from qualidade import require, rows, review

from revisoes import revisions, BASE
TREE, CANDIDATE, WORKFLOW = revisions(sys.argv[1])
versions = {'A':(BASE,1124),
            'C':(CANDIDATE,1125)}


def frame_time(row):
    return round(int(row['visual'])*1001/24, 2)


def switches(chunk):
    commands = rows(chunk, 'sportSwitch')
    records = []
    for i, cmd in enumerate(commands):
        t = int(cmd['sportSwitch'])
        limit = int(commands[i+1]['sportSwitch']) if i+1 < len(commands) else int(rows(chunk,'sportResult')[0]['t'])
        require(limit-t >= 60000, 'short switch')
        def first(name):
            return next((int(x[name])-t for x in rows(chunk, name) if t<=int(x[name])<limit),None)
        joint = first('sportBoth')
        require(joint is not None,'no joint progress')
        visuals = rows(chunk,'visual')
        prior = [v for v in visuals if int(v['t'])<=t]
        after = [v for v in visuals if t<int(v['t'])<limit and v['id']!=prior[-1]['id']] if prior else []
        require(prior and after, 'no switch markers')
        before = frame_time(prior[-1])
        regular = [v for v in after if int(v['t'])>=t+joint]
        require(regular, 'no post-progress marker')
        passed = next((int(v['t'])-t for v in regular if frame_time(v)>before), None)
        ticks = [x for x in rows(chunk,'sportTick') if t+joint<=int(x['sportTick'])<limit and x['playing']=='true']
        require(ticks and int(ticks[-1]['sportTick'])-t >= 60000, 'short active observation')
        positions = [int(x['seq'])*int(x['step'])*3003+int(x['pos']) for x in ticks]
        records.append(dict(to_B=cmd['toB']=='true', command_ms=t, observed_ms=limit-t,
            first_render_callback_ms=first('sportFrame'), first_audio_clock_ms=first('sportClock'),
            joint_ms=joint, first_new_surface_ms=int(after[0]['t'])-t,
            first_new_delta_ms=round(frame_time(after[0])-before,2),
            earlier_samples=sum(int(v['t'])<t+joint for v in after),
            post_joint_delta_ms=round(frame_time(regular[0])-before,2), past_last_scene_ms=passed,
            last_marker_age_ms=t-int(prior[-1]['t']), first_position_delta_ms=positions[0]-int(cmd['absolute']),
            minimum_reserve_ms=min(int(x['total']) for x in ticks)))
    return records


def window(chunk):
    published = rows(chunk,'sportPublished')
    require(published and all(t['count']=='20' for t in published), '20 segments')
    ticks = rows(chunk,'sportTick')
    load = rows(chunk, 'sportManifest')
    applied = rows(chunk,'sportApplied')
    require(load and applied, 'missing playlist')
    active = next(int(t['sportTick']) for t in ticks if t['playing']=='true')
    waits = []
    for i,tick in enumerate(ticks):
        at = int(tick['sportTick'])
        if at <= active or tick['state']!='2' or ticks[i-1]['state']=='2':
            continue
        ready = next((int(t['sportTick']) for t in ticks[i:] if t['state']=='3'),None)
        end = int(rows(chunk,'sportResult')[0]['t'])
        if ready is None:
            require(end>=at and ticks[-1]['state']=='2' and '--descrever' in sys.argv,
                    'incomplete wait, recovery unknown at capture end')
            print(f'Espera sem desfecho na captura. Limite inferior de {end-at} ms.', file=sys.stderr)
        last = lambda data,k: max((int(r[k]) for r in data if int(r[k])<=at),default=None)
        waits.append(dict(at=at, wait_ms=ready-at if ready else None,
                          incomplete_lower_bound_ms=None if ready else end-at, reserve=int(tick['total']), loading=tick['loading'],
            content_ms=int(tick['seq'])*3003+int(tick['pos']), last_server_ms=last(published,'sportPublished'),
            last_loaded_ms=last(load,'sportManifest'), last_applied_ms=last(applied,'sportApplied')))
    return waits


def analyze(root, edition):
    name = f'repair-{edition}-long'
    folder = root/('tcl-'+name)/name
    sha,code = versions[edition]
    require((folder/'revision.txt').read_text().strip()==sha,'revision')
    require((folder/'timeline.sha256').read_bytes()==(root/'tcl-repair-C/repair-C/timeline.sha256').read_bytes(),'media')
    for part in ['check','full']:
        require('OK (1 test)' in (folder/part/'instrument.txt').read_text(),name)
        installed = (folder/part/'installation.txt').read_text()
        require(f'code={code} ' in installed and 'abi=x86_64 sdk=36' in installed and
                'enabled=true persisted=true' in installed, name)
    out = {}
    for chunk in (folder/'full/observations.txt').read_text().split('sportCase=')[1:]:
        case = chunk.split()[0]
        result, = rows(chunk,'sportResult')
        post, = rows(chunk,'sportPost')
        require(int(post['requests'])==len(rows(chunk,'sportGet')), case+' count')
        q = review(chunk)
        item = dict(fatals=int(result['fatals']), errors=int(result['errors']),
                    terminal=result['terminal']=='true', segment_requests=int(post['requests']),
                    after_snapshot=int(post['requests'])-int(result['requests']), active=q['samples'])
        if not case.startswith('hole-'):
            require(not item['terminal'] and not item['fatals'] and not rows(chunk,'sport404'), case)
            if case.startswith('window-'):
                item['waiting'] = window(chunk)
                item['held_refresh'] = rows(chunk,'sportHeldRefresh')
                require(len(item['held_refresh'])==int(case=='window-list'),case)
                item['body_delays'] = len(rows(chunk,'sportBodyDelay'))
                require(item['body_delays']==int(case=='window-body'),case)
            else:
                item['switches'] = switches(chunk)
                require(len(item['switches'])==(2 if case=='aba' else 1),case)
        out[case] = item
    require(len(out)==12, 'missing scenario')
    return out


if __name__=='__main__':
    print(json.dumps({e:analyze(Path(sys.argv[1]), e) for e in versions},indent=2))
