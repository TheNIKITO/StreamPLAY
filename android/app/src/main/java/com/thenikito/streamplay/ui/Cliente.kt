package com.thenikito.streamplay.ui

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thenikito.streamplay.Conta
import com.thenikito.streamplay.Dia
import com.thenikito.streamplay.Estado
import com.thenikito.streamplay.Store
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

// Área do cliente (igual à do site, web/js/cliente.js): a próxima fatura e quantos dias faltam, pagar 1, 3 ou 6 meses
// adiantado pelo Pix, o que o plano tem, os canais liberados, os aparelhos da conta (o dono tira um aparelho daqui)
// e o avatar. Os valores e as datas de "pagar adiantado" vêm do servidor do Pix (POST /renovar), que cobra e dá baixa.

private val BR = Locale("pt", "BR")
private val POR = mapOf(1 to "mês", 3 to "trimestre", 6 to "semestre", 12 to "ano")
private val NOME_CICLO = mapOf(1 to "Mensal", 3 to "Trimestral", 6 to "Semestral", 12 to "Anual")
private fun numero(n: Int) = NumberFormat.getIntegerInstance(BR).format(n)
private fun qtd(n: Int, um: String, varios: String) = "${numero(n)} ${if (n == 1) um else varios}"
private fun meses(m: Int) = if (m == 1) "1 mês" else "$m meses"
private fun primeiroNome(s: String?) = (s ?: "").trim().split(Regex("\\s+")).firstOrNull() ?: ""
private fun dataLonga(d: Int): String {
    val c = Calendar.getInstance().apply { clear(); set(d / 10000, (d / 100) % 100 - 1, d % 100) }
    return SimpleDateFormat("EEEE, d 'de' MMMM", BR).format(c.time)
}

private val Perigo = Color(0xFFDC2626)
private enum class Tom(val cor: Color) { Verde(Cor.Verde), Amarelo(Color(0xFFF5C518)), Vermelho(Cor.VermelhoClaro), Azul(Color(0xFF60A5FA)), Cinza(Cor.Dim) }

/** A próxima fatura e quantos dias faltam (a fatura em aberto ou, sem ela, a próxima que o painel vai criar). */
class Situacao(val a: Conta.Acesso, val hoje: Int, val venc: Int?, val valor: Double, val ciclo: Int, val dias: Int?)

fun situacao(r: Conta.Resultado?, extra: Conta.Renovacao? = null): Situacao? {
    val a = r?.acesso ?: return null
    val hoje = r.hoje
    val temFatura = a.faturaVenc != null
    val venc = if (temFatura) a.faturaVenc else a.proxVenc ?: extra?.proxVenc
    val valor = if (temFatura) a.faturaValor ?: 0.0 else a.valor?.takeIf { it > 0 } ?: extra?.valor ?: 0.0
    return Situacao(a, hoje, venc, valor, a.ciclo, venc?.let { Dia.dias(hoje, it) })
}

/** Uma linha curta para o menu do perfil: "Próxima fatura 15/01 · faltam 12 dias". */
fun resumoVenc(r: Conta.Resultado?): String {
    val s = situacao(r) ?: return ""
    s.a.teste?.fim?.let { return "Teste grátis até ${Conta.quandoAcaba(it)}" }
    val d = s.dias ?: return "Conta ativa"
    val v = s.venc ?: return "Conta ativa"
    return when {
        d < 0 -> "Fatura vencida em ${Dia.fmtCurto(v)}"
        d == 0 -> "A fatura vence hoje"
        else -> "Próxima fatura ${Dia.fmtCurto(v)} · ${if (d == 1) "falta 1 dia" else "faltam $d dias"}"
    }
}

private fun quando(ms: Long): String {
    val agora = System.currentTimeMillis()
    val min = Math.round((agora - ms) / 60000.0)
    if (min < 60) return if (min <= 1) "agora há pouco" else "há $min minutos"
    val d = Dia.dias(Dia.de(ms), Dia.de(agora))
    val hora = SimpleDateFormat("HH:mm", BR).format(java.util.Date(ms))
    return when {
        d <= 0 -> "hoje às $hora"
        d == 1 -> "ontem às $hora"
        else -> "há $d dias"
    }
}

/** O Pix que está na tela: gerando, pronto (com o QR Code) ou deu erro. */
private class PixNaTela(val meses: Int, val estado: String, val p: Conta.Pix? = null, val erro: String? = null)

private fun assinatura(r: Conta.Resultado?): String {
    val a = r?.acesso ?: return ""
    return listOf(a.ativo, a.faturaVenc, a.faturaValor, a.proxVenc, a.bloqueiaEm, a.teste != null).joinToString("|")
}

@OptIn(ExperimentalComposeUiApi::class, ExperimentalLayoutApi::class)
@Composable
fun TelaCliente() {
    val m = medidas()
    val tv = m.tv
    val controle = usandoControle()
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    val primeiro = remember { FocusRequester() }
    val id = Store.acessoId
    BackHandler { Estado.fecharCliente() }

    var r by remember { mutableStateOf(Estado.contaAtual) }
    var renov by remember { mutableStateOf<Conta.Renovacao?>(null) }
    var renovErro by remember { mutableStateOf("") }
    var renovDe by remember { mutableStateOf<String?>(null) }
    var aparelhos by remember { mutableStateOf<List<Conta.ApConta>?>(null) }
    var apPergunta by remember { mutableStateOf<String?>(null) }
    var apRemovendo by remember { mutableStateOf<String?>(null) }
    var apErro by remember { mutableStateOf("") }
    // no controle: o "Remover" que recebe o foco depois de cancelar ou de remover (o botão focado some da tela)
    var apFocar by remember { mutableStateOf<String?>(null) }
    var escolha by remember { mutableIntStateOf(0) }
    var pix by remember { mutableStateOf<PixNaTela?>(null) }
    var assin0 by remember { mutableStateOf("") }
    var confirmado by remember { mutableStateOf("") }
    // quando o pagamento cai, a área do Pix (com o foco do controle) some: o foco vai para o plano escolhido, logo abaixo do aviso
    val escolhaFr = remember { FocusRequester() }
    LaunchedEffect(confirmado) {
        if (confirmado.isEmpty() || !controle) return@LaunchedEffect
        repeat(15) {
            delay(200)
            try { escolhaFr.requestFocus(); return@LaunchedEffect } catch (_: Exception) { }
        }
        try { primeiro.requestFocus() } catch (_: Exception) { }
    }
    var sair by remember { mutableStateOf(false) }

    fun carregarRenov(forcar: Boolean = false) {
        val a = r?.acesso
        if (id == null || a?.pixUrl.isNullOrBlank() || a?.teste != null) { renov = null; renovDe = null; return }
        val url = a!!.pixUrl!!
        if (!forcar && renovDe == url) return
        renovDe = url
        renov = null
        renovErro = ""
        scope.launch {
            try {
                renov = Conta.renovar(url, id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                renovErro = if (e is Conta.ErroPix) e.message ?: "" else "Não foi possível consultar os planos agora."
                if (renovErro.isEmpty()) renovErro = "Não foi possível consultar os planos agora."
                renovDe = null
            }
        }
    }

    LaunchedEffect(Unit) {
        if (controle) launch { delay(150); try { primeiro.requestFocus() } catch (_: Exception) { } }
        if (id == null) return@LaunchedEffect
        carregarRenov()
        launch { aparelhos = try { Conta.listarAparelhos(id) } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() } }
        // os dados mais novos da conta (a tela abre com os da última conferência)
        val n = Conta.verificar(id)
        if (n.acesso != null) {
            r = n
            Estado.contaRelida(n)
            carregarRenov()
        }
    }

    suspend fun conferirPagamento(manualmente: Boolean): Boolean {
        val conta = id ?: return true
        val n = Conta.verificar(conta)
        if (n.acesso != null && assin0.isNotEmpty() && assinatura(n) != assin0) {
            val ate = pix?.p?.ate
            r = n
            Estado.contaRelida(n)
            pix = null
            assin0 = ""
            confirmado = if (ate != null) "Pagamento confirmado! Você está em dia até ${Dia.fmt(ate)}." else "Pagamento confirmado! Obrigado."
            Estado.toast("Pagamento confirmado!")
            carregarRenov(forcar = true)
            return true
        }
        if (manualmente) Estado.toast("Ainda não caiu. Se já pagou, espere um minutinho.")
        return false
    }

    fun gerarPix(qm: Int) {
        val a = r?.acesso ?: return
        val url = a.pixUrl ?: return
        val conta = id ?: return
        pix = PixNaTela(qm, "gerando")
        scope.launch {
            try {
                // a conta "de antes" é lida junto: o pagamento só pode cair depois que o Pix existe
                val pp = async { Conta.pix(url, conta, qm) }
                val nn = async { Conta.verificar(conta) }
                val p = pp.await()
                val n = nn.await()
                if (pix?.meses != qm) return@launch
                if (n.acesso != null) r = n
                assin0 = assinatura(r)
                pix = PixNaTela(qm, "pronto", p)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (pix?.meses != qm) return@launch
                pix = PixNaTela(qm, "erro", erro = (if (e is Conta.ErroPix) e.message else null) ?: "Não foi possível gerar o Pix agora.")
            }
        }
    }

    // com o Pix na tela, confere sozinho se o pagamento caiu (a cada 8 s; depois de 20 min, a cada minuto)
    val esperando = pix?.estado == "pronto" && pix?.p?.pendente == true
    LaunchedEffect(esperando, pix) {
        if (!esperando) return@LaunchedEffect
        val inicio = System.currentTimeMillis()
        while (true) {
            delay(if (System.currentTimeMillis() - inicio > 20 * 60_000L) 60_000L else 8_000L)
            if (conferirPagamento(false)) break
        }
    }

    fun removerAp(x: Conta.ApConta) {
        val conta = id ?: return
        if (apRemovendo != null) return
        apRemovendo = x.id
        apErro = ""
        scope.launch {
            try {
                Conta.removerAparelho(conta, x.id)
                val antes = aparelhos.orEmpty()
                val i = antes.indexOfFirst { it.id == x.id }
                val outros = antes.filter { it.id != x.id && !it.eu }
                apFocar = (antes.drop(i + 1).firstOrNull { !it.eu } ?: outros.lastOrNull())?.id
                aparelhos = antes.filter { it.id != x.id }
                apPergunta = null
                Estado.toast("${x.nome} foi removido da conta.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                apErro = e.message ?: "Não consegui remover agora. Tente de novo."
            }
            apRemovendo = null
        }
    }

    val s = situacao(r, renov)
    val a = s?.a
    val contato = a?.negocio?.takeIf { it.isNotBlank() } ?: "o suporte"
    val av = Avatares.de(Store.avatar)

    // ---------- cartões ----------

    val cartaoVenc: @Composable () -> Unit = {
        when {
            s == null -> CartaoCli("Próxima fatura", Icones.CalendarioSite) {
                TextoDim("Não consegui ver os dados da sua conta agora. Verifique a internet.")
            }
            a!!.teste != null -> CartaoCli("Seu teste grátis", Icones.RelogioSite) {
                val t = a.teste!!
                val resta = maxOf(0L, (t.fim ?: 0L) - System.currentTimeMillis())
                val total = maxOf(1.0, t.horas * 3_600_000.0)
                val h = (resta / 3_600_000L).toInt()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Anel(
                        (resta / total).toFloat(), if (h >= 1) "$h" else "${Math.ceil(resta / 60000.0).toInt()}",
                        if (h >= 1) (if (h == 1) "hora" else "horas") else "minutos", Tom.Azul,
                    )
                    Spacer(Modifier.width(18.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (t.fim != null) "Até ${Conta.quandoAcaba(t.fim)}" else "Começando...", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        if ((a.faturaValor ?: 0.0) > 0) Text(Conta.dinheiro(a.faturaValor), color = Color.White, fontSize = 16.sp, modifier = Modifier.padding(top = 4.dp))
                        Text("Assine para continuar assistindo depois do teste.", color = Tom.Azul.cor, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
            s.venc == null -> CartaoCli("Próxima fatura", Icones.CalendarioSite) {
                TextoDim("Não há nenhuma fatura programada. Qualquer dúvida, fale com $contato.")
            }
            else -> CartaoCli("Próxima fatura", Icones.CalendarioSite) {
                val dias = s.dias ?: 0
                val atraso = dias < 0
                val tom = if (atraso) Tom.Vermelho else if (dias <= 3) Tom.Amarelo else Tom.Verde
                val frac = if (atraso) 1f else (dias / (s.ciclo * 30f)).coerceIn(0.02f, 1f)
                val n = kotlin.math.abs(dias)
                val rotulo = if (dias == 0) "vence hoje" else if (atraso) (if (n == 1) "dia de atraso" else "dias de atraso") else (if (n == 1) "dia" else "dias")
                val frase = when {
                    atraso -> "Venceu em ${Dia.fmt(s.venc)}. Pague para não perder o acesso."
                    dias == 0 -> "Vence hoje."
                    dias == 1 -> "Vence amanhã."
                    else -> "Faltam $dias dias para vencer."
                }
                val liberado = a.liberadoAte != null && a.liberadoAte >= s.hoje
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Anel(frac, if (dias == 0) "Hoje" else "$n", rotulo, tom)
                    Spacer(Modifier.width(18.dp))
                    Column(Modifier.weight(1f)) {
                        Text(Dia.fmt(s.venc), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                        Text(dataLonga(s.venc), color = Cor.Sub, fontSize = 14.sp)
                        if (s.valor > 0) Text(Conta.dinheiro(s.valor), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                        Text(frase, color = tom.cor, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
                if (atraso && a.bloqueiaEm != null && !liberado) Alerta("Se não for paga, o acesso é bloqueado em ${Dia.fmt(a.bloqueiaEm)}.", Tom.Vermelho)
                if (liberado) Alerta("Seu acesso foi liberado até ${Dia.fmt(a.liberadoAte!!)}.", Tom.Verde)
            }
        }
    }

    val cartaoPlano: @Composable () -> Unit = {
        CartaoCli("Seu plano", Icones.EstrelaSite) {
            val lib = Estado.lib
            val ciclo = s?.ciclo ?: 1
            val valor = a?.valor?.takeIf { it > 0 } ?: renov?.valor ?: 0.0
            Row(verticalAlignment = Alignment.Bottom) {
                Text(a?.plano?.takeIf { it.isNotBlank() } ?: NOME_CICLO[ciclo] ?: "Mensal", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f, fill = false))
                if (valor > 0) {
                    Spacer(Modifier.width(10.dp))
                    Text(
                        (if (a?.teste != null) "depois do teste, " else "") + "${Conta.dinheiro(valor)} por ${POR[ciclo] ?: "mês"}",
                        color = Cor.Sub, fontSize = 14.sp, modifier = Modifier.padding(bottom = 3.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            val itens = buildList {
                val f = lib?.allMovies?.size ?: 0
                val se = lib?.allSeries?.size ?: 0
                val c = lib?.allChannels?.size ?: 0
                if (f > 0) add(Icones.Filme to qtd(f, "filme", "filmes"))
                if (se > 0) add(Icones.Serie to qtd(se, "série", "séries"))
                if (c > 0) add(Icones.AoVivo to qtd(c, "canal ao vivo", "canais ao vivo"))
                if (a != null) add(Icones.PcSite to if (a.limite > 0) "Até ${qtd(a.limite, "aparelho", "aparelhos")} ao mesmo tempo" else "Aparelhos sem limite")
                add(Icones.Tv to "No site, no PC, no celular e na TV")
                add(Icones.Marcador to "Minha lista e \"Continuar assistindo\" em todos os aparelhos")
            }
            for ((ic, t) in itens) Row(Modifier.padding(top = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(28.dp).clip(RoundedCornerShape(7.dp)).background(Color(0x1AFFFFFF)), contentAlignment = Alignment.Center) {
                    Icon(ic, null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text(t, color = Color(0xFFDADAE2), fontSize = 14.sp)
            }
        }
    }

    // pagar: o QR Code e o "copia e cola" do Pix gerado (na TV, o QR Code grande ao lado do texto)
    val areaPix: @Composable (Int) -> Unit = area@{ qm ->
        val px = pix
        if (px == null || px.meses != qm || px.estado == "gerando") return@area
        if (px.estado == "erro") { Text(px.erro ?: "", color = Cor.VermelhoClaro, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp)); return@area }
        val p = px.p!!
        if (!p.pendente || p.copia == null) { TextoDim("Não há nada em aberto para pagar agora.", Modifier.padding(top = 10.dp)); return@area }
        val qr = remember(p.qr) {
            p.qr?.let { try { Base64.decode(it, Base64.DEFAULT).let { b -> BitmapFactory.decodeByteArray(b, 0, b.size) }?.asImageBitmap() } catch (_: Exception) { null } }
        }
        // o botão "Pagar" que tinha o foco some quando o Pix aparece: no controle, o foco vai para o Pix (e a tela rola até ele)
        val pixFr = remember { FocusRequester() }
        LaunchedEffect(p.copia) { if (controle) { delay(120); try { pixFr.requestFocus() } catch (_: Exception) { } } }
        val textos: @Composable ColumnScope.() -> Unit = {
            Text("Pix de ${Conta.dinheiro(p.valor)}", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            if (p.ate != null) Text("${meses(p.meses)}: você fica em dia até ${Dia.fmt(p.ate)}.", color = Cor.Sub, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp))
            TextoDim(
                if (tv) "No celular, abra o app do seu banco, escolha Pix e Pagar com QR Code e aponte a câmera para o código."
                else "Aponte a câmera do app do banco para o QR Code ou use o Pix copia e cola:",
                Modifier.padding(top = 8.dp),
            )
            if (!tv) {
                Text(p.copia, color = Cor.Dim, fontSize = 12.sp, fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                Botao("Copiar código Pix", {
                    clip.setText(AnnotatedString(p.copia))
                    Estado.toast("Código Pix copiado. Cole no app do seu banco (Pix copia e cola).")
                }, Modifier.padding(top = 8.dp), primario = true, focusRequester = pixFr)
            }
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Pulso()
                Spacer(Modifier.width(10.dp))
                Text("Esperando o pagamento. Quando cair, esta tela atualiza sozinha.", color = Cor.Verde, fontSize = 13.sp)
            }
            if (p.expira > 0) Text("Este Pix vale até ${Conta.quandoAcaba(p.expira)}.", color = Cor.Dim, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            Botao("Já paguei", { scope.launch { conferirPagamento(true) } }, Modifier.padding(top = 10.dp), icone = Icones.AtualizarSite,
                focusRequester = if (tv) pixFr else null)
        }
        val imagemQr: @Composable (Dp) -> Unit = { lado ->
            if (qr != null) Image(
                qr, "QR Code do Pix", filterQuality = FilterQuality.None,
                modifier = Modifier.size(lado).clip(RoundedCornerShape(8.dp)).background(Color.White).padding(10.dp),
            )
        }
        BoxWithConstraints(
            Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFF101015))
                .border(1.dp, Cor.Linha, RoundedCornerShape(10.dp)).padding(14.dp),
        ) {
            // QR ao lado do texto só quando sobra espaço para o texto; numa coluna estreita, o QR fica em cima
            if (qr != null && maxWidth >= 480.dp) Row(verticalAlignment = Alignment.CenterVertically) {
                imagemQr(if (tv) 200.dp else 190.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) { textos() }
            } else Column {
                if (qr != null) Box(Modifier.fillMaxWidth().padding(bottom = 12.dp), contentAlignment = Alignment.Center) { imagemQr(210.dp) }
                textos()
            }
        }
    }

    val botaoPagar: @Composable (Int, Double, String?) -> Unit = botao@{ qm, valor, texto ->
        val px = pix
        if (px?.meses == qm && px.estado == "pronto" && px.p?.pendente == true) return@botao
        val gerando = px?.meses == qm && px.estado == "gerando"
        Botao(
            if (gerando) "Gerando o Pix..." else texto ?: "Pagar ${Conta.dinheiro(valor)} com Pix", { gerarPix(qm) },
            Modifier.fillMaxWidth().padding(top = 14.dp), icone = Icones.CartaoSite, primario = true, habilitado = !gerando,
        )
    }

    val manual: @Composable (Conta.Opcao?) -> Unit = { op ->
        val chave = a?.pix
        if (chave.isNullOrBlank()) TextoDim("Para pagar, fale com $contato.", Modifier.padding(top = 10.dp))
        else Column(
            Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFF101015))
                .border(1.dp, Cor.Linha, RoundedCornerShape(10.dp)).padding(14.dp),
        ) {
            TextoDim("Pague ${if (op != null) Conta.dinheiro(op.valor) + " " else ""}pela chave Pix abaixo e mande o comprovante para $contato:")
            Text(chave, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
            if (!tv) Botao("Copiar chave Pix", { clip.setText(AnnotatedString(chave)); Estado.toast("Chave Pix copiada") }, Modifier.padding(top = 10.dp))
        }
    }

    val cartaoRenovar: @Composable () -> Unit = {
        when {
            a == null -> CartaoCli("Renovar", Icones.CartaoSite) { TextoDim("Sem conexão agora.") }
            a.teste != null -> CartaoCli("Assinar o StreamPLAY", Icones.CartaoSite) {
                if (confirmado.isNotEmpty()) Confirmado(confirmado)
                TextoDim("Gostou? Assine agora e continue assistindo sem parar${if ((a.faturaValor ?: 0.0) > 0) ", por ${Conta.dinheiro(a.faturaValor)}" else ""}.")
                if (!a.pixUrl.isNullOrBlank()) botaoPagar(0, a.faturaValor ?: 0.0, "Assinar agora com Pix") else manual(null)
                areaPix(0)
            }
            else -> CartaoCli("Renovar e pagar adiantado", Icones.CartaoSite) {
                val s = s!!
                if (confirmado.isNotEmpty()) Confirmado(confirmado)
                TextoDim(
                    if (s.dias != null && s.dias < 0) "Escolha por quanto tempo quer ficar em dia. Como a fatura já venceu, o tempo conta a partir do dia em que você pagar."
                    else "Escolha por quanto tempo quer ficar em dia. O tempo é somado ao que você já tem.",
                )
                val ops: List<Conta.Opcao>? = when {
                    a.pixUrl.isNullOrBlank() -> {
                        val v = a.valor ?: 0.0
                        if (v > 0) listOf(1, 3, 6).filter { it % s.ciclo == 0 }.map { mm -> Conta.Opcao(mm, Math.round(v * mm / s.ciclo * 100) / 100.0, mm / s.ciclo, null) }
                        else emptyList()
                    }
                    else -> renov?.opcoes
                }
                when {
                    ops == null && renovErro.isNotEmpty() -> {
                        Text(renovErro, color = Cor.VermelhoClaro, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
                        Botao("Tentar de novo", { carregarRenov(forcar = true) }, Modifier.padding(top = 10.dp), icone = Icones.AtualizarSite)
                    }
                    ops == null -> Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        repeat(3) { Box(Modifier.weight(1f).height(96.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x14FFFFFF))) }
                    }
                    ops.isEmpty() -> {
                        TextoDim("Para renovar a sua conta, fale com $contato.", Modifier.padding(top = 10.dp))
                        manual(null)
                    }
                    else -> {
                        if (ops.none { it.meses == escolha }) escolha = ops[0].meses
                        val op = ops.first { it.meses == escolha }
                        Row(Modifier.padding(top = 12.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(if (m.largo) 10.dp else 8.dp)) {
                            for (o in ops) OpcaoRenovar(o, s.ciclo, o.meses == escolha, Modifier.weight(1f).fillMaxHeight(), if (o.meses == escolha) escolhaFr else null) {
                                escolha = o.meses
                            }
                        }
                        if (!a.pixUrl.isNullOrBlank()) botaoPagar(op.meses, op.valor, null) else manual(op)
                        areaPix(op.meses)
                    }
                }
            }
        }
    }

    val cartaoCanais: @Composable () -> Unit = {
        val lib = Estado.lib
        val canais = lib?.allChannels ?: emptyList()
        CartaoCli("Canais liberados", Icones.AoVivo, extra = if (canais.isNotEmpty()) numero(canais.size) else null) {
            if (canais.isEmpty()) { TextoDim("A sua lista não tem canais ao vivo."); return@CartaoCli }
            val logos = canais.asSequence().filter { !it.logo.isNullOrBlank() }.take(if (m.largo) 12 else 8).toList()
            if (logos.size >= 4) Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (c in logos) Imagem(
                    c.logo, c.name, Modifier.size(width = 64.dp, height = 44.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x14FFFFFF)),
                    crop = false, tamanhoNome = 9.sp, padding = 6.dp,
                )
            }
            TextoDim(if (controle) "Escolha uma categoria para ver os canais dela:" else "Toque numa categoria para ver os canais dela:")
            FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (c in lib!!.channels) if (c.items.isNotEmpty()) CategoriaCanal(c.name, c.items.size) { Estado.irCanais(c.name) }
            }
        }
    }

    // O dono da conta tira um aparelho daqui (o mesmo que remover no painel): ele sai da conta e, se o plano estiver no
    // limite, só volta quando sobrar vaga. Este aparelho não tem o botão (para sair daqui é "Sair da conta").
    // Conta de teste grátis não remove (as regras não deixam: o teste usa os registros para achar aparelho repetido).
    val cartaoAparelhos: @Composable () -> Unit = {
        val lim = a?.limite ?: 0
        val podeRemover = a != null && a.teste == null
        val lista = aparelhos
        CartaoCli("Seus aparelhos", Icones.PcSite, extra = lista?.let { if (lim > 0) "${it.size} de $lim" else "${it.size}" }) {
            when {
                lista == null -> TextoDim("Carregando...")
                lista.isEmpty() -> TextoDim("Nenhum aparelho registrado ainda.")
                else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (x in lista) LinhaAparelho(
                        x, podeRemover, apPergunta == x.id, apRemovendo == x.id, apRemovendo != null, if (apPergunta == x.id) apErro else "",
                        focar = apFocar == x.id, focou = { apFocar = null },
                        perguntar = { apPergunta = x.id; apErro = "" }, cancelar = { apPergunta = null; apErro = ""; apFocar = x.id }, remover = { removerAp(x) },
                    )
                }
            }
            if (lim > 0 && lista != null && lista.size >= lim) TextoDim(
                if (podeRemover) "Você chegou no limite do plano. Para assistir em outro aparelho, remova um que não usa mais."
                else "Você chegou no limite do plano. Para trocar de aparelho, fale com $contato.",
                Modifier.padding(top = 10.dp),
            )
        }
    }

    val cartaoMais: @Composable () -> Unit = {
        CartaoCli("Ajuda e opções", Icones.AjudaSite) {
            TextoDim("Dúvidas sobre o pagamento ou a conta? Fale com $contato.")
            FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Botao("Trocar avatar", { Estado.escolhendoAvatar = true }, icone = Icones.RostoSite)
                Botao("Atualizar a lista", { Estado.fecharCliente(); Estado.atualizarListaAgora() }, icone = Icones.AtualizarSite)
                Botao("Sair da conta", { sair = true }, icone = Icones.SairSite)
            }
        }
    }

    // ---------- a tela ----------

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xCC000000))
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(Modifier.matchParentSize().bloqueiaToques { Estado.fecharCliente() })
        val topo = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val baixo = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        Column(
            Modifier
                .padding(top = if (m.largo) topo + (if (tv) 20.dp else 16.dp) else 0.dp, bottom = if (m.largo) baixo + 16.dp else 0.dp)
                .widthIn(max = if (tv) 1060.dp else 1000.dp)
                .fillMaxWidth(if (m.largo) 0.94f else 1f)
                .clip(RoundedCornerShape(if (m.largo) 14.dp else 0.dp))
                .background(Color(0xFF111116))
                .verticalScroll(rememberScrollState()),
        ) {
            // topo: avatar, nome, login e situação (com a cor do avatar no fundo)
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf((av?.cor1 ?: Cor.Vermelho).copy(alpha = 0.32f), Color.Transparent)))
                    .padding(horizontal = if (m.largo) 24.dp else 16.dp)
                    .padding(top = if (m.largo) 22.dp else topo + 14.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val lado = if (m.largo) 84.dp else 66.dp
                Box {
                    AvatarImagem(
                        Store.avatar, Store.login, lado,
                        Modifier.foco(RoundedCornerShape(lado * 0.26f), escala = 1.06f, focusRequester = primeiro) { Estado.escolhendoAvatar = true },
                        forma = RoundedCornerShape(lado * 0.26f),
                    )
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(2.dp).size(26.dp).clip(CircleShape).background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Edit, "Trocar avatar", tint = Color.Black, modifier = Modifier.size(15.dp)) }
                }
                Spacer(Modifier.width(if (m.largo) 18.dp else 14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Área do cliente", color = Cor.Sub, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    val nome = primeiroNome(a?.nome)
                    Text(if (nome.isNotEmpty()) "Olá, $nome!" else "Olá!", color = Color.White, fontSize = if (m.largo) 28.sp else 23.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icones.ContaSite, null, tint = Cor.Sub, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(Store.login ?: a?.login ?: "—", color = Cor.Sub, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        SeloSituacao(s)
                    }
                }
                Spacer(Modifier.width(8.dp))
                IconeBotao(Icons.Filled.Close, "Fechar", { Estado.fecharCliente() }, fundo = Color(0xFF2A2A2A), modifier = Modifier.align(Alignment.Top))
            }

            val margem = if (m.largo) 24.dp else 12.dp
            if (m.largo) {
                Row(Modifier.padding(horizontal = margem), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) { cartaoVenc(); cartaoRenovar(); cartaoMais() }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) { cartaoPlano(); cartaoAparelhos() }
                }
                Box(Modifier.padding(horizontal = margem).padding(top = 14.dp, bottom = 24.dp)) { cartaoCanais() }
            } else {
                Column(
                    Modifier.padding(horizontal = margem).padding(bottom = 24.dp + baixo),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    cartaoVenc(); cartaoRenovar(); cartaoPlano(); cartaoAparelhos(); cartaoCanais(); cartaoMais()
                }
            }
        }
    }

    if (sair) Confirmar(
        "Sair da sua conta? Para usar o StreamPLAY de novo, será preciso digitar o login e a senha.", "Sair",
        { sair = false; Estado.fecharCliente(); Estado.sairDaConta(null) }, { sair = false },
    )
}

// ---------- peças ----------

@Composable
private fun CartaoCli(titulo: String, icone: ImageVector, extra: String? = null, conteudo: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF19191F))
            .border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(12.dp)).padding(16.dp),
    ) {
        Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icone, null, tint = Cor.VermelhoClaro, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(9.dp))
            Text(titulo, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false))
            if (extra != null) {
                Spacer(Modifier.width(8.dp))
                Text(extra, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0x26FFFFFF)).padding(horizontal = 9.dp, vertical = 2.dp))
            }
        }
        conteudo()
    }
}

@Composable
private fun TextoDim(texto: String, modifier: Modifier = Modifier) {
    Text(texto, color = Cor.Sub, fontSize = 14.sp, lineHeight = 20.sp, modifier = modifier)
}

@Composable
private fun Alerta(texto: String, tom: Tom) {
    Row(
        Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(tom.cor.copy(alpha = 0.12f)).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (tom == Tom.Verde) Icones.EscudoSite else Icones.AjudaSite, null, tint = tom.cor, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(texto, color = Color.White, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

/** Aviso verde do pagamento: aparece na tela sozinho (a tela rola até ele, depois que o foco já foi para o plano). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Confirmado(texto: String) {
    val ver = remember { BringIntoViewRequester() }
    LaunchedEffect(texto) { delay(700); try { ver.bringIntoView() } catch (_: Exception) { } }
    Row(
        Modifier.bringIntoViewRequester(ver).padding(bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Cor.Verde.copy(alpha = 0.15f)).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Check, null, tint = Cor.Verde, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(texto, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SeloSituacao(s: Situacao?) {
    val (ic, texto, tom) = when {
        s == null -> Triple(null, "Sem conexão", Tom.Cinza)
        s.a.teste != null -> Triple(Icones.RelogioSite, "Teste grátis", Tom.Azul)
        s.dias == null -> Triple(Icones.EscudoSite, "Conta ativa", Tom.Verde)
        s.dias < 0 -> Triple(Icones.AjudaSite, "Fatura vencida", Tom.Vermelho)
        s.dias <= 3 -> Triple(Icones.RelogioSite, if (s.dias == 0) "Vence hoje" else "Vence em breve", Tom.Amarelo)
        else -> Triple(Icones.EscudoSite, "Em dia", Tom.Verde)
    }
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(tom.cor.copy(alpha = 0.16f)).padding(horizontal = 9.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (ic != null) { Icon(ic, null, tint = tom.cor, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)) }
        Text(texto, color = tom.cor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** O anel dos dias que faltam (cheio = o ciclo inteiro pela frente). */
@Composable
private fun Anel(frac: Float, grande: String, pequeno: String, tom: Tom) {
    val m = medidas()
    val lado = if (m.largo) 108.dp else 96.dp
    Box(Modifier.size(lado), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 9.dp.toPx()
            val r = (size.minDimension - w) / 2
            val canto = androidx.compose.ui.geometry.Offset(center.x - r, center.y - r)
            val tam = androidx.compose.ui.geometry.Size(r * 2, r * 2)
            drawArc(Color(0x24FFFFFF), 0f, 360f, false, canto, tam, style = Stroke(w))
            drawArc(tom.cor, -90f, 360f * frac.coerceIn(0f, 1f), false, canto, tam, style = Stroke(w, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(grande, color = Color.White, fontSize = if (grande.length > 3) 22.sp else 28.sp, fontWeight = FontWeight.Black, lineHeight = 30.sp)
            Text(pequeno, color = Cor.Sub, fontSize = 11.sp, textAlign = TextAlign.Center, lineHeight = 13.sp, modifier = Modifier.padding(horizontal = 10.dp))
        }
    }
}

@Composable
private fun Pulso() {
    val t = rememberInfiniteTransition(label = "pulso")
    val a by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "a")
    Box(Modifier.size(10.dp).alpha(a).clip(CircleShape).background(Cor.Verde))
}

@Composable
private fun OpcaoRenovar(o: Conta.Opcao, ciclo: Int, ativa: Boolean, modifier: Modifier, fr: FocusRequester?, onClick: () -> Unit) {
    var focado by remember { mutableStateOf(false) }
    val forma = RoundedCornerShape(10.dp)
    val normal = o.faturas * ciclo == o.meses
    Box(
        modifier
            .foco(forma, escala = 1.04f, borda = false, focusRequester = fr, aoFocar = { focado = it }, onClick = onClick)
            .background(if (ativa) Cor.Vermelho.copy(alpha = 0.16f) else Color(0x0FFFFFFF))
            .border(if (focado) 2.5.dp else 1.5.dp, if (focado) Color.White else if (ativa) Cor.VermelhoClaro else Color(0x33FFFFFF), forma)
            .padding(horizontal = 10.dp, vertical = 12.dp),
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(meses(o.meses), color = Cor.Sub, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(Conta.dinheiro(o.valor), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
            Text(
                if (!normal) "Inclui a fatura vencida" else if (o.meses > 1) "${Conta.dinheiro(o.valor / o.meses)} por mês" else "Mais 1 mês de acesso",
                color = Cor.Sub, fontSize = 11.sp, textAlign = TextAlign.Center, lineHeight = 14.sp, modifier = Modifier.padding(top = 2.dp),
            )
            if (o.ate != null) Text("Em dia até ${Dia.fmt(o.ate)}", color = Cor.Verde, fontSize = 11.sp, textAlign = TextAlign.Center, lineHeight = 14.sp,
                modifier = Modifier.padding(top = 4.dp))
        }
        if (ativa) Box(
            Modifier.align(Alignment.TopEnd).size(18.dp).clip(CircleShape).background(Cor.Vermelho),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(13.dp)) }
    }
}

@Composable
private fun CategoriaCanal(nome: String, n: Int, onClick: () -> Unit) {
    var focado by remember { mutableStateOf(false) }
    val forma = RoundedCornerShape(50)
    Row(
        Modifier
            .foco(forma, escala = 1.06f, borda = false, aoFocar = { focado = it }, onClick = onClick)
            .background(if (focado) Color.White else Color(0x14FFFFFF))
            .border(1.dp, if (focado) Color.White else Color(0x26FFFFFF), forma)
            .padding(horizontal = 13.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(nome, color = if (focado) Color.Black else Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 220.dp))
        Spacer(Modifier.width(7.dp))
        Text(numero(n), color = if (focado) Color(0xFF555555) else Cor.Dim, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun LinhaAparelho(
    x: Conta.ApConta, podeRemover: Boolean, perguntando: Boolean, removendo: Boolean, ocupado: Boolean, erro: String,
    focar: Boolean, focou: () -> Unit,
    perguntar: () -> Unit, cancelar: () -> Unit, remover: () -> Unit,
) {
    val m = medidas()
    val controle = usandoControle()
    val removerFr = remember { FocusRequester() }
    LaunchedEffect(focar, perguntando) {
        if (focar && !perguntando) {
            if (controle) { delay(80); try { removerFr.requestFocus() } catch (_: Exception) { } }
            focou()
        }
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (perguntando) Perigo.copy(alpha = 0.10f) else if (x.eu) Color(0x0FFFFFFF) else Color.Transparent)
            .border(1.dp, if (perguntando) Perigo.copy(alpha = 0.5f) else Color(0x1AFFFFFF), RoundedCornerShape(10.dp))
            .padding(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x1AFFFFFF)), contentAlignment = Alignment.Center) {
                Icon(if (x.tipo == "tv") Icones.Tv else if (x.tipo == "celular") Icones.CelularSite else Icones.PcSite, null, tint = Color.White, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(x.nome, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (x.eu) "Este aparelho" else if (x.online) "Conectado agora" else "Usado ${quando(x.visto)}", color = Cor.Dim, fontSize = 12.sp, maxLines = 1)
            }
            if (x.eu || x.online) {
                Spacer(Modifier.width(6.dp))
                Text("online", color = Cor.Verde, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Cor.Verde.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 2.dp))
            }
            if (podeRemover && !x.eu && !perguntando) {
                Spacer(Modifier.width(8.dp))
                if (m.largo) Botao("Remover", { if (!ocupado) perguntar() }, icone = Icons.Filled.Delete, tamanhoTexto = 14.sp, habilitado = !ocupado, focusRequester = removerFr)
                else IconeBotao(Icons.Filled.Delete, "Remover ${x.nome} da conta", { if (!ocupado) perguntar() }, tamanho = 38.dp, contorno = true, focusRequester = removerFr)
            }
        }
        if (perguntando) {
            Text(
                "Remover ${x.nome}? A vaga dele no seu plano fica livre para outro aparelho." +
                    if (x.online) " Ele está conectado agora: se continuar com a conta aberta, volta a ocupar uma vaga quando tiver uma livre." else "",
                color = Color.White, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp),
            )
            val cancelarFr = remember { FocusRequester() }
            LaunchedEffect(Unit) { if (controle) { delay(80); try { cancelarFr.requestFocus() } catch (_: Exception) { } } }
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BotaoPerigo(if (removendo) "Removendo..." else "Remover", !removendo, remover)
                Botao("Cancelar", { if (!removendo) cancelar() }, focusRequester = cancelarFr, tamanhoTexto = 14.sp)
            }
            if (erro.isNotEmpty()) Text(erro, color = Cor.VermelhoClaro, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

/** Botão vermelho-escuro de "Remover" (com o controle, fica branco como os outros). */
@Composable
private fun BotaoPerigo(texto: String, habilitado: Boolean, onClick: () -> Unit) {
    var focado by remember { mutableStateOf(false) }
    val frente = if (focado) Color.Black else Color.White
    Row(
        Modifier
            .foco(RoundedCornerShape(6.dp), escala = 1.06f, borda = false, aoFocar = { focado = it }) { if (habilitado) onClick() }
            .background(if (focado) Color.White else Perigo.copy(alpha = if (habilitado) 1f else 0.5f))
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Delete, null, tint = frente, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(7.dp))
        Text(texto, color = frente, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
