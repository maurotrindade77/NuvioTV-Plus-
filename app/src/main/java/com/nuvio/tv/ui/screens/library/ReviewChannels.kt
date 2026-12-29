package com.nuvio.tv.ui.screens.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.*
import com.nuvio.tv.data.local.*
import com.nuvio.tv.domain.model.LibraryEntry
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames

@Composable
internal fun ReviewChannels(entries: List<LibraryEntry>, shelf: ChannelShelf, dismiss: () -> Unit,
                            catalog: () -> Unit, apply: (LibraryEntry, LiveChannel?) -> Unit) {
    var selected by remember(shelf.scope, entries) { mutableStateOf<LibraryEntry?>(null) }
    val item = selected
    val first = remember { FocusRequester() }
    fun back() { if (item == null) dismiss() else selected = null }
    Dialog(onDismissRequest = { back() }) {
        Column(Modifier.background(Color(0xff152230)).padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(item?.name ?: "Revisar canais antigos", color = Color.White, style = MaterialTheme.typography.titleLarge)
            Button(onClick = { back() }, modifier = Modifier.focusRequester(first)) {
                Text(if (item == null) "Concluir" else "Voltar sem alterar")
            }
            LaunchedEffect(item) { first.requestFocusAfterFrames() }
            if (item == null) {
                Text("Selecione apenas canais que aparecem como séries. A correção vale neste perfil e preserva a biblioteca original.",
                    color = Color.LightGray)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(8.dp)) {
                    items(entries) { entry ->
                        Button(onClick = { selected = entry }) {
                            val linked = entry.reviewKey() in shelf.corrections
                            Text((if (linked) "Vinculado  ·  " else "") + entry.name)
                        }
                    }
                }
            } else if (item.reviewKey() in shelf.corrections) {
                Text("Voltar a exibir em Séries mantém o favorito em TV ao vivo.", color = Color.LightGray)
                Button(onClick = { apply(item, null); selected = null }) { Text("Desfazer vínculo") }
            } else {
                val options = remember(item, shelf) {
                    (listOfNotNull(item.asChannel(shelf)) + shelf.favorites.filter {
                        item.acceptsTarget(shelf, it)
                    }.sortedByDescending { it.title.equals(item.name, true) }).distinctBy { it.key }
                }
                Text("Confirme o canal correspondente para colocá-lo em Canais e Favoritos. Se faltar, favorite-o na TV ao vivo e volte aqui.",
                    color = Color.LightGray)
                Button(onClick = catalog) { Text("Ir à TV ao vivo") }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(8.dp)) {
                    items(options, key = { it.key }) { channel ->
                        Button(onClick = { apply(item, channel); selected = null }) {
                            Text("Vincular a ${channel.title}  ·  ${channel.addon}")
                        }
                    }
                }
            }
        }
    }
}
