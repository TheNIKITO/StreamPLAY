package com.thenikito.streamplay.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.draw.drawBehind
import com.thenikito.streamplay.Top10
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.thenikito.streamplay.Cartao
import com.thenikito.streamplay.Category
import com.thenikito.streamplay.Estado
import com.thenikito.streamplay.Ia
import com.thenikito.streamplay.Item
import com.thenikito.streamplay.Kind
import com.thenikito.streamplay.Library
import com.thenikito.streamplay.M3U
import com.thenikito.streamplay.PlayRequest
import com.thenikito.streamplay.Resume
import com.thenikito.streamplay.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

private class Grade(val titulo: String, val itens: List<Item>)

private class Linha(val titulo: String, val cartoes: List<Cartao>, val total: Int, val todos: List<Item>?, val continuar: Boolean = false)

/** Fileira de categoria; na aba Início o título diz se é de filmes ou de séries. */
private class LinhaCat(val titulo: String, val cat: Category)

private fun linhasDe(lib: Library, kind: Kind?): List<LinhaCat> {
    if (kind != null) return lib.cats(kind).filter { it.items.isNotEmpty() }.map { LinhaCat(it.name, it) }
    // Início: lançamentos de filmes e de séries, depois as primeiras categorias de cada um, alternadas
    val f = lib.cats(Kind.Movie).filter { it.items.isNotEmpty() }
    val s = lib.cats(Kind.Series).filter { it.items.isNotEmpty() }
    val l = ArrayList<LinhaCat>()
    f.filter { it.isRelease }.forEach { l.add(LinhaCat("Filmes em lançamento", it)) }
    s.filter { it.isRelease }.forEach { l.add(LinhaCat("Séries em lançamento", it)) }
    val fr = f.filter { !it.isRelease }.take(6)
    val sr = s.filter { !it.isRelease }.take(6)
    for (i in 0 until maxOf(fr.size, sr.size)) {
        fr.getOrNull(i)?.let { l.add(LinhaCat("Filmes • ${it.name}", it)) }
        sr.getOrNull(i)?.let { l.add(LinhaCat("Séries • ${it.name}", it)) }
    }
    return l
}

/** Página de Filmes, Séries, Início (inicio: filmes e séries juntos) ou Minha lista (kind = null). */
@Composable
fun TelaNavegar(lib: Library, kind: Kind?, inicio: Boolean = false) {
    var grade by remember { mutableStateOf<Grade?>(null) }
    var escolherCategoria by remember { mutableStateOf(false) }
    val versao = Store.versao.intValue

    // a busca só filtra depois que a pessoa para de digitar (no modo IA, nada enquanto digita: o pedido vai no pesquisar)
    var termo by remember { mutableStateOf(if (Estado.modoIa) "" else Estado.busca) }
    LaunchedEffect(Estado.busca, Estado.modoIa) {
        if (Estado.busca.isBlank() || Estado.modoIa) termo = "" else { delay(260); termo = Estado.busca.trim() }
    }
    var resultados by remember { mutableStateOf<List<Item>?>(null) }
    LaunchedEffect(termo, lib) {
        resultados = null
        if (termo.isNotBlank()) resultados = withContext(Dispatchers.Default) { buscar(lib, kind, termo) }
    }
    // busca com IA (botão ✨): pergunta ao servidor e cruza a resposta com a lista
    val pedido = Estado.pedidoIa
    var ia by remember { mutableStateOf<RespostaIa?>(null) }
    LaunchedEffect(pedido, lib) {
        ia = null
        if (pedido == null) return@LaunchedEffect
        ia = try {
            val r = withContext(Dispatchers.IO) { Ia.perguntar(pedido) }
            val pool = if (kind == null) lib.allMovies + lib.allSeries else lib.all(kind)
            val itens = withContext(Dispatchers.Default) { Ia.achar(r, pool) }
            RespostaIa("✨ " + r.frase.trim().ifEmpty { pedido }, itens, null)
        } catch (e: Ia.Erro) {
            RespostaIa("✨ $pedido", emptyList(), e.message)
        }
    }

    BackHandler(Estado.busca.isNotEmpty() || pedido != null) { Estado.limparBusca() }
    BackHandler(grade != null && Estado.busca.isEmpty() && pedido == null) { grade = null }

    val g = grade
    val r = ia
    when {
        pedido != null -> GradeItens(
            r?.titulo ?: "✨ $pedido", r?.itens ?: emptyList(), voltar = { Estado.limparBusca() },
            vazio = if (r?.erro != null) Pair("Não deu para perguntar à IA", r.erro)
            else Pair("A IA não achou nada parecido na sua lista", "Tente pedir de outro jeito."),
            carregando = r == null,
        )
        termo.isNotBlank() -> GradeItens(
            "Resultados para \"$termo\"", resultados ?: emptyList(), voltar = { Estado.limparBusca() },
            vazio = Pair("Nada encontrado para \"$termo\"", "Confira a ortografia ou tente outro nome."), carregando = resultados == null,
        )
        kind == null && !inicio -> GradeItens(
            "Minha lista", remember(lib, versao) { favoritos(lib, null) }, voltar = null,
            vazio = Pair("Sua lista está vazia", "Abra um filme ou série e toque no botão + (ou segure o cartão) para guardar aqui."),
        )
        g != null -> GradeItens(g.titulo, g.itens, voltar = { grade = null }, vazio = Pair("Nada por aqui", ""))
        else -> Feed(lib, kind, aoCategorias = { escolherCategoria = true }, verTudo = { t, l -> grade = Grade(t, l) })
    }

    if (escolherCategoria && kind != null) {
        DialogoCategorias(lib.cats(kind).filter { it.items.isNotEmpty() }) { c ->
            escolherCategoria = false
            if (c != null) grade = Grade(c.name, c.items)
        }
    }
}

private class RespostaIa(val titulo: String, val itens: List<Item>, val erro: String?)

private fun buscar(lib: Library, kind: Kind?, termo: String): List<Item> {
    val q = M3U.norm(termo)
    val pool = if (kind == null) lib.allMovies + lib.allSeries else lib.all(kind)
    val achados = ArrayList<Item>()
    for (i in pool) {
        val n = i.busca ?: M3U.norm(i.name).also { i.busca = it }
        if (n.contains(q)) achados.add(i)
    }
    return achados.sortedBy { if (it.busca!!.startsWith(q)) 0 else 1 }
}

private fun favoritos(lib: Library, kind: Kind?): List<Item> =
    Store.favorites.mapNotNull { lib.get(it) }.filter { it.kind != Kind.Channel && (kind == null || it.kind == kind) }

private fun cartao(i: Item, naFileiraDeLancamentos: Boolean = false) = Cartao(
    i,
    sub = null,
    isNew = i.isRelease && !naFileiraDeLancamentos,
    progress = if (i.kind == Kind.Movie) Store.watched(i.key) else 0.0,
)

fun favoritar(i: Item) {
    val on = Store.toggleFav(i.key)
    Estado.enviarSincronia()
    Estado.toast(
        if (i.kind == Kind.Channel) (if (on) "${i.name} adicionado aos favoritos" else "${i.name} removido dos favoritos")
        else if (on) "Adicionado à Minha lista" else "Removido da Minha lista",
    )
}

@Composable
private fun topoConteudo() = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + alturaTopo()

// ---------- Feed (destaque + fileiras) ----------

@Composable
private fun Feed(lib: Library, kind: Kind?, aoCategorias: () -> Unit, verTudo: (String, List<Item>) -> Unit) {
    val m = medidas()
    val versao = Store.versao.intValue
    val cats = remember(lib, kind) { linhasDe(lib, kind) }
    val pool = remember(lib, kind) {
        val todos = if (kind == null) lib.allMovies + lib.allSeries else lib.all(kind)
        val lanc = cats.filter { it.cat.isRelease }.flatMap { it.cat.items }.distinct()
        var p = (lanc.ifEmpty { todos }).asSequence().filter { !it.logo.isNullOrEmpty() || it.hasBackdrop }.take(15).toList()
        if (p.isEmpty()) p = todos.take(15)
        p
    }
    val dinamicas = remember(lib, kind, versao) {
        val l = ArrayList<Linha>()
        val cont = Resume.continueCards(lib, kind)
        if (cont.isNotEmpty()) l.add(Linha("Continuar assistindo", cont, cont.size, null, continuar = true))
        val favs = favoritos(lib, kind)
        if (favs.isNotEmpty()) l.add(Linha("Minha lista", favs.take(40).map { cartao(it) }, favs.size, favs))
        l
    }
    // Top 10 da semana (igual ao site): só aparece com pelo menos 3 que existem na lista deste cliente
    val top10 = Estado.top10
    val top = remember(lib, kind, top10) { Top10.de(lib, top10, kind) }
    val escopo = rememberCoroutineScope()
    val estado = rememberLazyListState()
    LaunchedEffect(estado) {
        snapshotFlow { if (estado.firstVisibleItemIndex > 0) 1f else (estado.firstVisibleItemScrollOffset / 250f).coerceIn(0f, 1f) }
            .collect { Estado.topoSolido = it }
    }

    if (cats.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(top = topoConteudo() + 60.dp, start = m.margem, end = m.margem)) {
            if (kind == null) Mensagem(
                "Nenhum filme ou série na sua lista ainda",
                "Os filmes e séries do seu arquivo .m3u aparecem aqui. Os canais ficam na aba Canais.",
            ) else Mensagem(
                if (kind == Kind.Movie) "Nenhum filme na sua lista ainda" else "Nenhuma série na sua lista ainda",
                if (kind == Kind.Movie)
                    "Adicione filmes no seu arquivo .m3u com group-title=\"FILMES\" (ou \"FILMES | Lançamentos\") — o StreamPLAY atualiza sozinho."
                else
                    "Adicione episódios no seu arquivo .m3u com group-title=\"SERIES\" e o nome no formato \"Nome da Série S01E01\". O StreamPLAY organiza por temporada sozinho.",
            )
        }
        return
    }

    LazyColumn(
        state = estado,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 48.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
    ) {
        // quando o foco volta para o destaque, mostra ele inteiro (título e descrição)
        item(key = "destaque") { Destaque(pool, kind, kind != null && cats.size > 1, aoCategorias) { escopo.launch { estado.animateScrollToItem(0) } } }
        if (top.size >= 3) item(key = "top10") { FileiraTop10(kind, top) }
        items(dinamicas, key = { "d:" + it.titulo }) { l -> Fileira(l.titulo, l.cartoes, l.total, l.todos?.let { t -> { verTudo(l.titulo, t) } }, l.continuar) }
        items(cats, key = { "c:" + it.titulo + "|" + it.cat.name }) { l ->
            val c = l.cat
            val cartoes = remember(c, versao) { c.items.take(40).map { cartao(it, c.isRelease) } }
            Fileira(l.titulo, cartoes, c.items.size, { verTudo(l.titulo, c.items) })
        }
    }
}

@Composable
private fun Destaque(pool: List<Item>, kind: Kind?, mostrarCategorias: Boolean, aoCategorias: () -> Unit, aoFocar: () -> Unit) {
    val m = medidas()
    var indice by remember(pool) { mutableIntStateOf(if (pool.isEmpty()) 0 else Random.nextInt(pool.size)) }
    var focado by remember { mutableStateOf(false) }
    val tocar = remember { FocusRequester() }
    val controle = usandoControle()
    AlvoDoTopo(tocar)

    LaunchedEffect(pool) {
        while (true) {
            delay(11_000)
            if (pool.size >= 2 && !focado && !Estado.playerNaTela && Estado.detalhes == null) indice = (indice + 1) % pool.size
        }
    }
    LaunchedEffect(Unit) {
        if (controle && Estado.focoInicialPendente) {
            Estado.focoInicialPendente = false
            delay(150)
            try { tocar.requestFocus() } catch (_: Exception) { }
        }
    }

    val item = pool.getOrNull(indice) ?: return
    // deixa a primeira fileira aparecer sem rolar (como no PC)
    val altura = if (m.largo) min(m.larguraTela * 0.42f, m.alturaTela * 0.7f).coerceIn(260.dp, 600.dp)
    else (m.larguraTela * 1.3f).coerceIn(420.dp, 620.dp)
    val versao = Store.versao.intValue

    Box(Modifier.fillMaxWidth().height(altura).onFocusChanged { if (it.hasFocus && !focado) aoFocar(); focado = it.hasFocus }.focusGroup()) {
        Crossfade(item, animationSpec = tween(700), label = "destaque") { FundoDestaque(it, altura) }
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(0f to Cor.Fundo.copy(alpha = 0.95f), 0.36f to Cor.Fundo.copy(alpha = 0.75f), 0.72f to Color.Transparent)))
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Cor.Fundo)))

        Row(
            Modifier.statusBarsPadding().padding(top = alturaTopo(), start = m.margem),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (kind != null) Text(if (kind == Kind.Movie) "Filmes" else "Séries", fontSize = if (m.largo) 28.sp else 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
            if (mostrarCategorias) {
                Spacer(Modifier.width(18.dp))
                var f by remember { mutableStateOf(false) }
                Row(
                    Modifier
                        .foco(RoundedCornerShape(6.dp), borda = false, aoFocar = { f = it }, onClick = aoCategorias)
                        .background(if (f) Color.White else Cor.Fundo.copy(alpha = 0.8f))
                        .border(1.dp, Color(0x66FFFFFF), RoundedCornerShape(6.dp))
                        .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Categorias", color = if (f) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Icon(Icons.Filled.KeyboardArrowDown, null, tint = if (f) Color.Black else Color.White)
                }
            }
        }

        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = m.margem, end = m.margem, bottom = 20.dp)
                .widthIn(max = 640.dp),
        ) {
            RotuloTipo(item.kindLabel)
            Text(
                tituloDestaque(item.name), color = Color.White, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontSize = if (m.largo) 44.sp else 30.sp, lineHeight = if (m.largo) 48.sp else 34.sp),
                modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.isRelease) Selo("LANÇAMENTO", Modifier.padding(end = 12.dp))
                Text(item.meta, color = Color(0xFFC8C8D0), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!item.plot.isNullOrBlank()) Text(
                item.plot!!, color = Color.White, fontSize = if (m.largo) 16.sp else 14.sp, lineHeight = if (m.largo) 23.sp else 20.sp,
                maxLines = if (m.largo) 3 else 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp),
            )
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Botao(textoAssistir(item, versao), { Estado.tocar(PlayRequest.forItem(item)) }, icone = Icons.Filled.PlayArrow, primario = true, focusRequester = tocar)
                Botao(if (m.largo) "Mais informações" else "Detalhes", { Estado.abrirDetalhes(item) }, icone = Icons.Filled.Info)
            }
        }
    }
}

/** "This Is Going to" + "Hurt" em vermelho; com uma palavra só, fica tudo branco. */
private fun tituloDestaque(nome: String) = androidx.compose.ui.text.buildAnnotatedString {
    val n = nome.trim()
    val i = n.lastIndexOf(' ')
    if (i <= 0) { append(n); return@buildAnnotatedString }
    append(n.substring(0, i + 1))
    pushStyle(androidx.compose.ui.text.SpanStyle(color = Cor.VermelhoClaro)); append(n.substring(i + 1)); pop()
}

@Suppress("UNUSED_PARAMETER")
private fun textoAssistir(item: Item, versao: Int): String {
    if (item.kind == Kind.Movie) return if (Store.watched(item.key) > 0) "Continuar" else "Assistir"
    val ep = Resume.episodeFor(item) ?: return "Assistir"
    return if (Store.getProgress(ep.key) != null || ep != item.episodes.firstOrNull()) "Continuar ${ep.label}" else "Assistir"
}

@Composable
fun FundoDestaque(item: Item, altura: androidx.compose.ui.unit.Dp) {
    val m = medidas()
    Box(Modifier.fillMaxSize()) {
        if (item.hasBackdrop) {
            Imagem(item.backdrop, item.name, Modifier.fillMaxSize())
        } else {
            // sem imagem larga: a capa desfocada no fundo e a capa inteira do lado
            Imagem(item.logo, item.name, Modifier.fillMaxSize().alpha(0.45f), tamanhoNome = 1.sp, miniatura = true)
            if (m.largo) Imagem(
                item.logo, item.name,
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = m.margem * 2, top = 40.dp)
                    .height(altura * 0.72f)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, Cor.Linha, RoundedCornerShape(8.dp)),
                tamanhoNome = 22.sp,
            )
        }
    }
}

// ---------- Fileiras ----------

@Composable
private fun Fileira(titulo: String, cartoes: List<Cartao>, total: Int, verTudo: (() -> Unit)?, continuar: Boolean = false) {
    val m = medidas()
    Column(Modifier.padding(top = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = m.margem), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 4.dp, height = if (m.largo) 22.dp else 18.dp).clip(RoundedCornerShape(2.dp)).background(Cor.Vermelho))
            Spacer(Modifier.width(10.dp))
            Text(
                titulo, color = Color.White, fontSize = if (m.largo) 20.sp else 17.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            if (verTudo != null && total > 6) {
                var f by remember { mutableStateOf(false) }
                Text(
                    "Ver tudo ›", color = if (f) Color.Black else Cor.Link, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .foco(RoundedCornerShape(6.dp), borda = false, aoFocar = { f = it }, onClick = verTudo)
                        .background(if (f) Color.White else Color.Transparent)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = m.margem, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(cartoes, key = { it.item.key + "|" + (it.ep?.key ?: "") }) {
                if (continuar) CartaoContinuar(it, Modifier.width(m.cartao)) else CartaoPoster(it, Modifier.width(m.cartao))
            }
            if (verTudo != null && total > cartoes.size) item(key = "tudo") {
                var f by remember { mutableStateOf(false) }
                Box(
                    Modifier
                        .width(m.cartao)
                        .aspectRatio(2f / 3f)
                        .foco(RoundedCornerShape(6.dp), aoFocar = { f = it }, onClick = verTudo)
                        .background(if (f) Cor.Hover else Cor.Cartao),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Ver todos\n($total)", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
    }
}

// ---------- Top 10 da semana ----------

/** A fileira do Top 10: o selo "TOP 10", o título e as capas com o número grande atrás (como no site). */
@Composable
private fun FileiraTop10(kind: Kind?, itens: List<Item>) {
    val m = medidas()
    val titulo = when (kind) { Kind.Movie -> "Filmes mais vistos da semana"; Kind.Series -> "Séries mais vistas da semana"; else -> "Mais vistos da semana" }
    val sub = when (kind) {
        Kind.Movie -> "O que mais assistiram no StreamPLAY"
        Kind.Series -> "As que mais assistiram no StreamPLAY"
        else -> "Filmes e séries que mais assistiram no StreamPLAY"
    }
    Column(
        Modifier
            .padding(top = 14.dp)
            .fillMaxWidth()
            .background(Brush.verticalGradient(0f to Color(0x21E50914), 0.55f to Color(0x0AE50914), 1f to Color.Transparent))
            .drawBehind { drawRect(Color(0x59E50914), size = androidx.compose.ui.geometry.Size(size.width, 1.dp.toPx())) }
            .padding(top = 14.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = m.margem), verticalAlignment = Alignment.CenterVertically) {
            val lado = if (m.largo) 42.dp else 36.dp
            Column(
                Modifier.size(lado).clip(RoundedCornerShape(5.dp)).background(Cor.Vermelho),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Text("TOP", color = Color.White, fontSize = if (m.largo) 9.sp else 8.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp, lineHeight = 9.sp)
                Text("10", color = Color.White, fontSize = if (m.largo) 19.sp else 16.sp, fontWeight = FontWeight.Black, lineHeight = 18.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(titulo, color = Color.White, fontSize = if (m.largo) 20.sp else 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sub, color = Cor.Sub, fontSize = if (m.largo) 13.sp else 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = m.margem, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(itens, key = { _, it -> "top:" + it.key }) { i, it -> CartaoTop10(i + 1, it) }
        }
    }
}

/** Capa do Top 10: o número grande (contorno branco; vermelho com o foco) atrás da capa, à esquerda. */
@Composable
private fun CartaoTop10(posicao: Int, item: Item) {
    val m = medidas()
    var focado by remember { mutableStateOf(false) }
    val dez = posicao == 10
    val largura = m.cartao * (if (dez) 2.02f else 1.62f)
    val alturaCapa = m.cartao * 1.5f
    val fonte = with(androidx.compose.ui.platform.LocalDensity.current) { (m.cartao * 1.38f).toSp() }
    val contorno = with(androidx.compose.ui.platform.LocalDensity.current) { (if (m.largo) 5.dp else 3.5.dp).toPx() }
    Box(Modifier.width(largura)) {
        Box(Modifier.width(largura).height(alturaCapa), contentAlignment = Alignment.BottomStart) {
            val estilo = androidx.compose.ui.text.TextStyle(
                fontSize = fonte, fontWeight = FontWeight.Black, lineHeight = fonte * 0.8f,
                letterSpacing = fonte * (if (dez) -0.14f else -0.09f),
                lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
                    androidx.compose.ui.text.style.LineHeightStyle.Alignment.Bottom, androidx.compose.ui.text.style.LineHeightStyle.Trim.Both,
                ),
            )
            // contorno embaixo e o preenchimento escuro por cima (como o paint-order: stroke fill do site)
            Text("$posicao", style = estilo.copy(
                color = if (focado) Cor.VermelhoClaro else Color(0xD1FFFFFF),
                drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(width = contorno * 2, join = androidx.compose.ui.graphics.StrokeJoin.Round),
            ), maxLines = 1, softWrap = false)
            Text("$posicao", style = estilo.copy(color = Color(0xFF0B0B0E)), maxLines = 1, softWrap = false)
        }
        CartaoPoster(Cartao(item), Modifier.width(m.cartao).align(Alignment.TopEnd), aoFocar = { focado = it })
    }
}

/** Capa em pé (como no app antigo), com o nome embaixo. */
@Composable
fun CartaoPoster(c: Cartao, modifier: Modifier = Modifier, focusRequester: FocusRequester? = null, aoFocar: ((Boolean) -> Unit)? = null) {
    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .foco(RoundedCornerShape(6.dp), focusRequester = focusRequester, aoFocar = aoFocar, onLongClick = { favoritar(c.item) }) { Estado.abrirCartao(c) },
        ) {
            Imagem(c.item.logo, c.item.name, Modifier.fillMaxSize())
            if (c.isNew) Selo("NOVO", Modifier.align(Alignment.TopStart).padding(6.dp))
            if (c.hasProgress) BarraProgresso(c.progress.toFloat(), Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(6.dp))
        }
        Text(
            c.sub ?: c.item.name, color = Cor.Sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 5.dp, start = 2.dp, end = 2.dp),
        )
    }
}

/** Continuar assistindo: capa em pé, nome, "T1 • E4" (ou quanto falta) e a barra de progresso embaixo. */
@Composable
private fun CartaoContinuar(c: Cartao, modifier: Modifier = Modifier) {
    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .foco(RoundedCornerShape(6.dp), onLongClick = { favoritar(c.item) }) { Estado.abrirCartao(c) },
        ) {
            Imagem(c.item.logo, c.item.name, Modifier.fillMaxSize())
        }
        Text(c.item.name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 7.dp, start = 2.dp, end = 2.dp))
        if (c.sub != null) Text(c.sub, color = Cor.Dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 1.dp, start = 2.dp, end = 2.dp))
        BarraProgresso(c.progress.toFloat(), Modifier.fillMaxWidth().padding(top = 6.dp, start = 2.dp, end = 2.dp))
    }
}

// ---------- Grade (categoria, busca, Minha lista) ----------

@Composable
private fun GradeItens(titulo: String, itens: List<Item>, voltar: (() -> Unit)?, vazio: Pair<String, String>, carregando: Boolean = false) {
    val m = medidas()
    val versao = Store.versao.intValue
    val estado = rememberLazyGridState()
    LaunchedEffect(Unit) { Estado.topoSolido = 1f }
    val primeiro = remember { FocusRequester() }
    val voltarFr = remember { FocusRequester() }
    AlvoDoTopo(if (itens.isEmpty() && voltar != null) voltarFr else primeiro)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(m.cartao),
        state = estado,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = m.margem, end = m.margem, top = topoConteudo() + 8.dp,
            bottom = 48.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
        ),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "titulo") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
                if (voltar != null) {
                    IconeBotao(Icons.AutoMirrored.Filled.ArrowBack, "Voltar", voltar, focusRequester = voltarFr)
                    Spacer(Modifier.width(8.dp))
                }
                Text(titulo, fontSize = if (m.largo) 28.sp else 22.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
                if (itens.isNotEmpty()) Text(
                    "  ${itens.size} ${if (itens.size == 1) "título" else "títulos"}", color = Cor.Dim, fontSize = 14.sp,
                )
            }
        }
        if (carregando) item(span = { GridItemSpan(maxLineSpan) }, key = "carregando") {
            Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Cor.Vermelho) }
        } else if (itens.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }, key = "vazio") {
            Mensagem(vazio.first, vazio.second, Modifier.padding(top = 40.dp))
        }
        itemsIndexed(itens, key = { _, it -> it.key }) { i, it -> CartaoPoster(remember(it, versao) { cartao(it) }, focusRequester = if (i == 0) primeiro else null) }
    }
}

@Composable
private fun DialogoCategorias(cats: List<Category>, escolher: (Category?) -> Unit) {
    val primeiro = remember { FocusRequester() }
    val controle = usandoControle()
    Dialog(onDismissRequest = { escolher(null) }) {
        Column(
            Modifier
                .widthIn(max = 460.dp)
                .heightIn(max = 560.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Cor.Painel)
                .border(1.dp, Cor.Linha, RoundedCornerShape(12.dp))
                .padding(vertical = 12.dp),
        ) {
            Text("Categorias", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            LazyColumn {
                items(cats.size) { i ->
                    val c = cats[i]
                    var f by remember { mutableStateOf(false) }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .foco(RoundedCornerShape(0.dp), escala = 1f, borda = false, focusRequester = if (i == 0) primeiro else null, aoFocar = { f = it }) { escolher(c) }
                            .background(if (f) Color.White else Color.Transparent)
                            .padding(horizontal = 20.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(c.name, color = if (f) Color.Black else Color.White, fontSize = 16.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(c.items.size.toString(), color = if (f) Color.DarkGray else Cor.Dim, fontSize = 13.sp)
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { if (controle) { delay(120); try { primeiro.requestFocus() } catch (_: Exception) { } } }
}
