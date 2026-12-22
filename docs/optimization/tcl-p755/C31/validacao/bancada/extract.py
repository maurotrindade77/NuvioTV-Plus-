"""Extrai os leitores de revisões fixas de uma cópia Git do NuvioTV. Não altera a cópia."""
from pathlib import Path
import subprocess,re,sys
out=Path(__file__).resolve().parent/'lab'
out.mkdir(exist_ok=True)
refs={'stable':'4cb3e3492a1e17a911702e74926bedecd593edea','base':'7f7af4cceba72ceab845a8243942e445cfa807c6','dev':'9334ffaab79d81bdfed59c13429bef3050e50e62','beta':'7a344a8fba3ab136e3afb1d7795bf1bfbf189de7'}
def read(label,name):
    f='app/src/main/java/com/nuvio/tv/ui/screens/player/'+name+'.kt'
    return subprocess.check_output(['git','-C',sys.argv[1],'show',refs[label]+':'+f],text=True)
for label in ['stable','base','dev']:
    package='study.'+label
    files=['PlayerPlaybackNetworking','LoggingDataSource','PlaybackConnectionEvents']
    if label!='stable': files.append('HlsParameterSetInitDataSource')
    if label=='dev': files.append('RedirectPinningDataSource')
    for name in files:
        s=read(label,name)
        if label=='dev': assert s==read('beta',name)
        s=s.replace('package com.nuvio.tv.ui.screens.player','package '+package+'\nimport com.nuvio.tv.ui.screens.player.*')
        (out/(label+name+'.kt')).write_text(s)
    m=read(label,'PlayerMediaSourceFactory')
    rec=read(label,'PlayerRuntimeControllerErrorRecovery')
    if label=='dev':
        assert m==read('beta','PlayerMediaSourceFactory') and rec==read('beta','PlayerRuntimeControllerErrorRecovery')
    policy=m[m.index('private class PlayerLoadErrorHandlingPolicy'):]
    policy=policy[:policy.index('        alternativeTrackAvailable\n')+len('        alternativeTrackAvailable\n')]
    fn=re.search(r"internal fun isRetryablePlaybackError\(.*?internal fun isPermanentHttpStatus.*?\n    code == [^\n]+",rec,re.S).group()
    clean=m[m.index('        fun sanitizeHeaders('):m.index('        fun normalizePlaybackRequest(')]
    src=read(label,'PlayerRuntimeControllerStreams')
    init=read(label,'PlayerRuntimeControllerInitialization')
    seek1=re.search(r'val resumePositionMs = currentPlaybackPositionMs\(\).*',src).group()
    seek2=re.search(r'if \(resumePositionMs > 0L\) \{\s+pendingResumeProgress = null\s+_uiState.update \{ it.copy\(pendingSeekPosition = resumePositionMs\) \}\s+\}',src).group()
    seek3=re.search(r'_uiState.value.pendingSeekPosition\?\.let \{ position ->\s+seekTo\(position\)',init).group()
    code="""package %s
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.nuvio.tv.core.util.findCause
import java.net.SocketTimeoutException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
%s
%s
%s
fun policy():LoadErrorHandlingPolicy=PlayerLoadErrorHandlingPolicy()
private data class State(val pendingSeekPosition:Long?=null)
fun seek(value:Long):Long? {
    fun currentPlaybackPositionMs():Long?=value
    val _uiState=MutableStateFlow(State())
    var pendingResumeProgress:Long?=null
    var result:Long?=null
    fun seekTo(position:Long) { result=position }
    %s
    %s
    %s
    }
    return result
}
"""%(package,policy,fn,clean,seek1,seek2,seek3)
    (out/(label+'Policy.kt')).write_text(code)
    print(label,len(files),len(policy),len(clean),seek1)
for filename,is_test in [('HardwareVideoDecoderSelector',False),('HardwareVideoDecoderSelectorTest',True)]:
    path='app/src/'+('test' if is_test else 'main')+'/java/com/nuvio/tv/ui/screens/player/'+filename+'.kt'
    def get(ref): return subprocess.check_output(['git','-C',sys.argv[1],'show',refs[ref]+':'+path],text=True)
    code=get('dev')
    assert code==get('beta')
    code=code.replace('package com.nuvio.tv.ui.screens.player','package study.dev\nimport com.nuvio.tv.ui.screens.player.PlayerRuntimeController')
    (out/(filename+'.kt')).write_text(code)
