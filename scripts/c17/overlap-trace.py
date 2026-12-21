"""Log only synthetic segment lengths/sequences in an ephemeral FullDebug TV job."""
import os
from pathlib import Path

if os.getenv('TCL_LAB_STAGE') != 'overlap' or os.getenv('TCL_ANDROID_FIXTURES_ONLY') != 'true' or os.getenv('C17_LAB') != 'repair-X':
    raise SystemExit('Only available for the dedicated Android TV trace')
base=Path('app/src/main/java/com/nuvio/tv/ui/screens/player')
def insert(name,items):
    p=base/(name+'.kt')
    s=p.read_text()
    for marker,line in items:
        if s.count(marker)!=1:raise ValueError(marker)
        s=s.replace(marker,marker+'\n        android.util.Log.i("C21Clock", "overlap='+line+'")')
    p.write_text(s)
insert('HlsLiveOverlap',[
    ('playlist = manifest?.takeIf { continuous(it.mediaPlaylist) }','applied first=${playlist?.mediaPlaylist?.mediaSequence}'),
    ('parts.addLast(part)','store seq=${part.id.sequence} bytes=${part.length}'),
    ('@Synchronized fun capture(manifest: HlsManifest, positionMs: Long): Proof? {','capture enabled=$enabled position=$positionMs n=${parts.size}'),
    ('val current = known[index] ?: return null','current index=$index n=${known.values.count { it != null }}'),
    ('val (group, offsetUs) = select(id, length) ?: return null','partition parts=${group.size} offset=$offsetUs'),
    ('match = result','match offset=$offsetUs'),
    ('val proof = incoming','begin enabled=$enabled incoming=${proof!=null} length=$length manifest=${playlist!=null}'),
    ('val id = playlist?.repairSegment(url) ?: return null','block=${id.sequence} duration=${id.durationUs}'),
    ('val evidence = match ?: return null','destination amb=$ambiguous'),
])
insert('HlsRepairDataSource',[
    ('val length = source.open(dataSpec)','open length=$length direct=${binding.exchange?.direct} code=${source.responseCode} pos=${dataSpec.position} flags=${dataSpec.flags}'),
])
insert('PlayerRuntimeControllerInitialization',[
    ('var handoff = liveHandoff','prepare handoff=${handoff!=null} proof=${handoff?.proof!=null}'),
    ('val verified = transfer.verified(requested, list) ?: return','verified value=$verified'),
    ('val transfer = handoff?.takeIf { commandSerial == switchCommand }','ready current=${transfer!=null}'),
])
p=Path('app/src/androidTest/java/com/nuvio/tv/ui/screens/player/C24SportTest.kt')
s=p.read_text().replace('short -> listOf("direct")','short -> listOf("direct")\n            trial=="repair-X-full" -> listOf("ab-delayed-full","ab-delayed-trim","ab-delayed","ab-shared")')
p.write_text(s)
