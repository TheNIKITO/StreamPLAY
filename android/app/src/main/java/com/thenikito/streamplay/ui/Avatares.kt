package com.thenikito.streamplay.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.thenikito.streamplay.Estado
import com.thenikito.streamplay.R
import com.thenikito.streamplay.Store
import com.thenikito.streamplay.iniciais
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Os avatares do site (web/js/avatares.js): os mesmos desenhos, convertidos em res/drawable/av_*.xml. O escolhido fica
 * em Store.avatar e, para aparecer nos outros aparelhos da conta, em acessos/{id}/sync/perfil (só o nome, ex.: "pipoca").
 */
class Avatar(val id: String, val nome: String, val cor1: Color, val cor2: Color, val desenho: Int)

object Avatares {
    val todos = listOf(
    Avatar("sorriso", "Sorriso", Color(0xFFFF2A35), Color(0xFF7A0309), R.drawable.av_sorriso),
    Avatar("alegria", "Alegria", Color(0xFF3B82F6), Color(0xFF0B2A66), R.drawable.av_alegria),
    Avatar("piscada", "Piscadinha", Color(0xFF22C55E), Color(0xFF0B4320), R.drawable.av_piscada),
    Avatar("estiloso", "Estiloso", Color(0xFFFBBF24), Color(0xFFB45309), R.drawable.av_estiloso),
    Avatar("surpresa", "Surpresa", Color(0xFFA78BFA), Color(0xFF3B1D8F), R.drawable.av_surpresa),
    Avatar("fofura", "Fofura", Color(0xFFF472B6), Color(0xFF86104D), R.drawable.av_fofura),
    Avatar("pipoca", "Pipoca", Color(0xFF1D3557), Color(0xFF0A1424), R.drawable.av_pipoca),
    Avatar("claquete", "Claquete", Color(0xFF4B5563), Color(0xFF0F141C), R.drawable.av_claquete),
    Avatar("controle", "Gamer", Color(0xFF10B981), Color(0xFF064E3B), R.drawable.av_controle),
    Avatar("foguete", "Foguete", Color(0xFF0EA5E9), Color(0xFF172554), R.drawable.av_foguete),
    Avatar("fantasma", "Fantasma", Color(0xFF6366F1), Color(0xFF1E1B4B), R.drawable.av_fantasma),
    Avatar("robo", "Robô", Color(0xFF64748B), Color(0xFF0F172A), R.drawable.av_robo),
    Avatar("alien", "Alien", Color(0xFF84CC16), Color(0xFF1F3A08), R.drawable.av_alien),
    Avatar("gato", "Gato", Color(0xFFFB923C), Color(0xFF9A3412), R.drawable.av_gato),
    Avatar("panda", "Panda", Color(0xFF4ADE80), Color(0xFF14532D), R.drawable.av_panda),
    Avatar("coroa", "Realeza", Color(0xFFBE123C), Color(0xFF3B0716), R.drawable.av_coroa),
    Avatar("raio", "Raio", Color(0xFF1E293B), Color(0xFF020617), R.drawable.av_raio),
    Avatar("oculos-3d", "Óculos 3D", Color(0xFFE11D48), Color(0xFF1D4ED8), R.drawable.av_oculos_3d),
    Avatar("estrela", "Estrela", Color(0xFFF59E0B), Color(0xFF92400E), R.drawable.av_estrela),
    Avatar("tv", "TV", Color(0xFF06B6D4), Color(0xFF164E63), R.drawable.av_tv),
    )
    private val mapa = todos.associateBy { it.id }
    fun de(id: String?): Avatar? = id?.let { mapa[it] }
    fun existe(id: String?) = de(id) != null
}

/** Fundo em degradê como o linear-gradient(145deg, cor1, cor2) do site. */
private fun Modifier.degrade(c1: Color, c2: Color) = this.drawBehind {
    val a = Math.toRadians(145.0)
    val dx = sin(a).toFloat()
    val dy = -cos(a).toFloat()
    val meio = (abs(size.width * dx) + abs(size.height * dy)) / 2f
    drawRect(Brush.linearGradient(listOf(c1, c2), start = Offset(center.x - dx * meio, center.y - dy * meio), end = Offset(center.x + dx * meio, center.y + dy * meio)))
}

/** O avatar (ou as iniciais do login, se não escolheu nenhum). */
@Composable
fun AvatarImagem(id: String?, login: String?, tamanho: Dp, modifier: Modifier = Modifier, forma: Shape = CircleShape) {
    val a = Avatares.de(id)
    Box(
        modifier.size(tamanho).clip(forma).degrade(a?.cor1 ?: Cor.VermelhoClaro, a?.cor2 ?: Color(0xFF7A0309)),
        contentAlignment = Alignment.Center,
    ) {
        if (a != null) Image(painterResource(a.desenho), a.nome, Modifier.fillMaxSize())
        else Text(
            iniciais(login ?: "U").ifEmpty { "U" }, color = Color.White, fontWeight = FontWeight.ExtraBold,
            fontSize = (tamanho.value * 0.36f).sp, maxLines = 1,
        )
    }
}

/** Botão do perfil na barra de cima: o avatar redondo (com o controle, ganha o anel branco). */
@Composable
fun BotaoAvatar(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.size(42.dp), contentAlignment = Alignment.Center) {
        AvatarImagem(
            Store.avatar, Store.login, 32.dp,
            Modifier.foco(CircleShape, escala = 1.12f, onClick = onClick),
        )
    }
}

/** Janela de escolher o avatar (sem enviar foto: só os desenhos do app). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DialogoAvatar(fechar: () -> Unit) {
    val m = medidas()
    val controle = usandoControle()
    val atual = Store.avatar?.takeIf { Avatares.existe(it) }
    val focoAtual = remember { FocusRequester() }
    // tamanho mínimo de cada desenho; o tamanho final é calculado para as colunas encherem a largura da janela
    val minimo = if (m.tv) 76.dp else if (m.largo) 84.dp else 62.dp
    val espaco = if (m.largo) 14.dp else 10.dp
    fun escolher(id: String?) {
        Estado.mudarAvatar(id)
        Estado.toast(if (id != null) "Avatar trocado!" else "Pronto: voltou para as iniciais.")
        fechar()
    }
    Dialog(onDismissRequest = fechar, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .padding(16.dp)
                .widthIn(max = if (m.tv) 760.dp else 640.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Cor.Painel)
                .border(1.dp, Cor.Linha, RoundedCornerShape(14.dp))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Escolha o seu avatar", fontSize = 21.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(
                        "Ele aparece lá em cima e nos outros aparelhos em que você entrar com esta conta.",
                        fontSize = 14.sp, color = Cor.Sub, lineHeight = 19.sp, modifier = Modifier.padding(top = 4.dp),
                    )
                }
                IconeBotao(Icons.Filled.Close, "Fechar", fechar, fundo = Color(0xFF2A2A2A))
            }
            BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 18.dp)) {
                val colunas = maxOf(3, ((maxWidth + espaco) / (minimo + 8.dp + espaco)).toInt())
                // 1 dp de folga: com o arredondamento para pixels, o último da linha às vezes não cabia e descia
                val lado = (maxWidth - espaco * (colunas - 1)) / colunas - 9.dp
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(espaco),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    maxItemsInEachRow = colunas,
                ) {
                    for (a in Avatares.todos) OpcaoAvatar(a.id, a.nome, lado, a.id == atual, if (a.id == atual) focoAtual else null) { escolher(a.id) }
                    OpcaoAvatar(null, "Iniciais", lado, atual == null, if (atual == null) focoAtual else null) { escolher(null) }
                }
            }
        }
    }
    LaunchedEffect(Unit) { if (controle) { delay(150); try { focoAtual.requestFocus() } catch (_: Exception) { } } }
}

@Composable
private fun OpcaoAvatar(id: String?, nome: String, lado: Dp, ativo: Boolean, fr: FocusRequester?, onClick: () -> Unit) {
    var focado by remember { mutableStateOf(false) }
    val forma = RoundedCornerShape(lado * 0.23f)
    Column(Modifier.width(lado + 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(lado + 8.dp)
                .then(if (ativo || focado) Modifier.border(3.dp, if (focado) Color.White else Color(0xB3FFFFFF), RoundedCornerShape(lado * 0.23f + 4.dp)) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            AvatarImagem(
                id, Store.login, lado,
                Modifier.foco(forma, escala = 1.07f, borda = false, focusRequester = fr, aoFocar = { focado = it }, onClick = onClick),
                forma = forma,
            )
        }
        Text(
            nome, fontSize = 12.sp, color = if (ativo || focado) Color.White else Cor.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (ativo) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.padding(top = 5.dp),
        )
    }
}
