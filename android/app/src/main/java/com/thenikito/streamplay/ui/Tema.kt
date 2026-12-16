package com.thenikito.streamplay.ui

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.material3.MaterialTheme
import kotlin.math.abs
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// identidade 1.3.0: fundo quase preto azulado, vermelho de destaque (igual ao PC)
object Cor {
    val Fundo = Color(0xFF0D0D11)
    val Painel = Color(0xFF141419)
    val Cartao = Color(0xFF1A1A20)
    val Hover = Color(0xFF2A2A32)
    val Sub = Color(0xFFB3B3BC)
    val Dim = Color(0xFF8A8A94)
    val Vermelho = Color(0xFFE50914)
    val VermelhoClaro = Color(0xFFFF2A35)
    val Linha = Color(0x33FFFFFF)
    val Link = Color(0xFFD0D0D8)
    val Verde = Color(0xFF46D369)
    val Texto = Color(0xFFE5E5E5)
    val Cinza = Color(0x996D6D6E)
}

val LocalTv = staticCompositionLocalOf { false }

/** Só nos testes (versão de depuração): trata o emulador de TV como celular. */
var forcarCelular = false

fun ehTv(ctx: Context): Boolean {
    if (forcarCelular) return false
    val ui = ctx.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    return ui?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
        ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StreamPlayTema(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val tv = remember { ehTv(ctx) }
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Cor.Vermelho,
            onPrimary = Color.White,
            secondary = Color.White,
            background = Cor.Fundo,
            surface = Cor.Painel,
            surfaceVariant = Cor.Cartao,
            onSurface = Color.White,
            onBackground = Color.White,
        ),
    ) {
        CompositionLocalProvider(LocalTv provides tv, LocalBringIntoViewSpec provides RolagemMinima, content = content)
    }
}

/**
 * Na TV, o Compose rola as listas até o item focado ficar a 30% da tela; isso esconde o topo do destaque e dos
 * detalhes. Aqui a lista só rola o necessário para o item aparecer inteiro (como no celular).
 */
@OptIn(ExperimentalFoundationApi::class)
private object RolagemMinima : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val fim = offset + size
        return when {
            offset >= 0 && fim <= containerSize -> 0f
            offset < 0 && fim > containerSize -> 0f
            abs(offset) < abs(fim - containerSize) -> offset
            else -> fim - containerSize
        }
    }
}

/** Controle remoto / teclado (na TV, ou um teclado no celular): aí o foco aparece e é movido pelo app. */
@Composable
fun usandoControle(): Boolean = LocalTv.current || LocalInputModeManager.current.inputMode == InputMode.Keyboard

class Medidas(
    val largo: Boolean,
    val tv: Boolean,
    val margem: Dp,
    val cartao: Dp,
    val canal: Dp,
    val larguraTela: Dp,
    val alturaTela: Dp,
)

@Composable
fun medidas(): Medidas {
    val c = LocalConfiguration.current
    val tv = LocalTv.current
    val w = c.screenWidthDp
    val largo = w >= 600
    return Medidas(
        largo = largo,
        tv = tv,
        margem = if (tv) 48.dp else if (largo) 32.dp else 16.dp,
        cartao = if (tv) 120.dp else if (largo) 128.dp else 108.dp,
        canal = if (tv) 150.dp else if (largo) 170.dp else 150.dp,
        larguraTela = w.dp,
        alturaTela = c.screenHeightDp.dp,
    )
}

/** Ícones que não existem no pacote básico do Material (desenhados aqui para não pesar o APK). */
object Icones {
    private fun icone(nome: String, vararg caminhos: String, contorno: Boolean = false): ImageVector {
        val b = ImageVector.Builder(nome, 24.dp, 24.dp, 24f, 24f)
        for (d in caminhos) {
            if (contorno) b.addPath(addPathNodes(d), stroke = SolidColor(Color.White), strokeLineWidth = 2f)
            else b.addPath(addPathNodes(d), fill = SolidColor(Color.White))
        }
        return b.build()
    }

    val Pausa = icone("pausa", "M6,5h4v14H6z", "M14,5h4v14h-4z")
    val Proximo = icone("proximo", "M6,6L14.5,12L6,18z", "M16,6h2v12h-2z")
    val Voltar10 = icone("voltar10", "M12,5V1L7,6l5,5V7c3.31,0 6,2.69 6,6s-2.69,6 -6,6 -6,-2.69 -6,-6H4c0,4.42 3.58,8 8,8s8,-3.58 8,-8 -3.58,-8 -8,-8z")
    val Avancar10 = icone("avancar10", "M12,5V1l5,5 -5,5V7c-3.31,0 -6,2.69 -6,6s2.69,6 6,6 6,-2.69 6,-6h2c0,4.42 -3.58,8 -8,8s-8,-3.58 -8,-8 3.58,-8 8,-8z")
    val Legendas = icone(
        "legendas",
        "M20,4H4C2.9,4 2,4.9 2,6v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V6C22,4.9 21.1,4 20,4zM4,12h4v2H4V12zM14,18H4v-2h10V18zM20,18h-4v-2h4V18zM20,14H10v-2h10V14z",
    )
    val Velocidade = icone("velocidade", "M3.5,15a8.5,8.5 0,1 1,17 0", "M12,15L16.5,9.5", contorno = true)
    val Tv = icone("tv", "M21,3H3C1.9,3 1,3.9 1,5v12c0,1.1 0.9,2 2,2h5v2h8v-2h5c1.1,0 1.99,-0.9 1.99,-2L23,5C23,3.9 22.1,3 21,3zM21,17H3V5h18V17z")
    val Transmitir = icone("transmitir", "M2.5,8 V5.5 A1.5,1.5 0 0 1 4,4 H20 A1.5,1.5 0 0 1 21.5,5.5 V18.5 A1.5,1.5 0 0 1 20,20 H14 M2.5,12.5 A7.5,7.5 0 0 1 10,20 M2.5,16.5 A3.5,3.5 0 0 1 6,20 M2.5,19.8 V20", contorno = true)
    val Episodios = icone("episodios", "M3,5h18v2H3z", "M3,11h18v2H3z", "M3,17h18v2H3z")
    val Acima = icone("acima", "M7,15l5,-5 5,5z")
    // abas e barra de cima (traço, como no PC)
    val Inicio = icone("inicio", "M3.5,11 L12,3.5 L20.5,11 M5.5,9.5 V20.5 H10 V14.5 H14 V20.5 H18.5 V9.5", contorno = true)
    val AoVivo = icone("aovivo", "M7.5,8.5 A6.4,6.4 0 0 0 7.5,17.5 M16.5,8.5 A6.4,6.4 0 0 1 16.5,17.5 M4.6,5.6 A10.5,10.5 0 0 0 4.6,20.4 M19.4,5.6 A10.5,10.5 0 0 1 19.4,20.4 M12,11.6 A1.4,1.4 0 1 1 11.99,11.6 Z", contorno = true)
    val Filme = icone("filme", "M3.5,4.5 H20.5 V19.5 H3.5 Z M7.5,4.5 V19.5 M16.5,4.5 V19.5 M3.5,9.5 H7.5 M3.5,14.5 H7.5 M16.5,9.5 H20.5 M16.5,14.5 H20.5", contorno = true)
    val Serie = icone("serie", "M3,7.5 H21 V20 H3 Z M8,3 L12,7.5 L16,3", contorno = true)
    val EstrelaContorno = icone("estrela", "M12,2.5 L14.9,8.6 L21.5,9.3 L16.6,13.8 L18,20.4 L12,17 L6,20.4 L7.4,13.8 L2.5,9.3 L9.1,8.6 Z", contorno = true)
    val Marcador = icone("marcador", "M6,3.5 H18 V20.5 L12,16 L6,20.5 Z", contorno = true)
    val Sino = icone("sino", "M6,16.5 V11 A6,6 0 0 1 18,11 V16.5 L19.5,18 H4.5 Z M10,20.8 H14", contorno = true)
    val Usuario = icone("usuario", "M12,3 A9,9 0 1 1 11.99,3 Z M12,7 A3.3,3.3 0 1 1 11.99,7 Z M6.2,18.6 A6.6,6.6 0 0 1 17.8,18.6", contorno = true)
    val LogoPlay = icone("logoplay", "M7.2,3.3 C5.6,2.4 4.5,3.1 4.5,4.9 V19.1 C4.5,20.9 5.6,21.6 7.2,20.7 L19.6,13.6 C21.1,12.8 21.1,11.2 19.6,10.4 Z")
    val Abaixo = icone("abaixo", "M7,10l5,5 5,-5z")
    // do site (web/js/ui.js), para a área do cliente
    val CalendarioSite = icone("calendario", "M19 3h-1V1h-2v2H8V1H6v2H5c-1.11 0-1.99.9-1.99 2L3 19a2 2 0 0 0 2 2h14c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zm0 16H5V8h14v11zM7 10h5v5H7z")
    val CartaoSite = icone("cartao", "M20 4H4c-1.11 0-1.99.89-1.99 2L2 18c0 1.11.89 2 2 2h16c1.11 0 2-.89 2-2V6c0-1.11-.89-2-2-2zm0 14H4v-6h16v6zm0-10H4V6h16v2z")
    val RelogioSite = icone("relogio", "M11.99 2C6.47 2 2 6.48 2 12s4.47 10 9.99 10C17.52 22 22 17.52 22 12S17.52 2 11.99 2zM12 20c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8zm.5-13H11v6l5.25 3.15.75-1.23-4.5-2.67z")
    val EscudoSite = icone("escudo", "M12 1L3 5v6c0 5.55 3.84 10.74 9 12 5.16-1.26 9-6.45 9-12V5l-9-4zm-2 16l-4-4 1.41-1.41L10 14.17l6.59-6.59L18 9l-8 8z")
    val AjudaSite = icone("ajuda", "M11 18h2v-2h-2v2zm1-16C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 18c-4.41 0-8-3.59-8-8s3.59-8 8-8 8 3.59 8 8-3.59 8-8 8zm0-14c-2.21 0-4 1.79-4 4h2c0-1.1.9-2 2-2s2 .9 2 2c0 2-3 1.75-3 5h2c0-2.25 3-2.5 3-5 0-2.21-1.79-4-4-4z")
    val PcSite = icone("pc", "M21 2H3c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h7v2H8v2h8v-2h-2v-2h7c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm0 14H3V4h18v12z")
    val CelularSite = icone("celular", "M17 1.01L7 1c-1.1 0-2 .9-2 2v18c0 1.1.9 2 2 2h10c1.1 0 2-.9 2-2V3c0-1.1-.9-1.99-2-1.99zM17 19H7V5h10v14z")
    val RostoSite = icone("rosto", "M11.99 2C6.47 2 2 6.48 2 12s4.47 10 9.99 10C17.52 22 22 17.52 22 12S17.52 2 11.99 2zM12 20c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8zm3.5-9c.83 0 1.5-.67 1.5-1.5S16.33 8 15.5 8 14 8.67 14 9.5s.67 1.5 1.5 1.5zm-7 0c.83 0 1.5-.67 1.5-1.5S9.33 8 8.5 8 7 8.67 7 9.5 7.67 11 8.5 11zm3.5 6.5c2.33 0 4.31-1.46 5.11-3.5H6.89c.8 2.04 2.78 3.5 5.11 3.5z")
    val SairSite = icone("sair", "M10.09 15.59L11.5 17l5-5-5-5-1.41 1.41L12.67 11H3v2h9.67l-2.58 2.59zM19 3H5a2 2 0 0 0-2 2v4h2V5h14v14H5v-4H3v4a2 2 0 0 0 2 2h14c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2z")
    val ContaSite = icone("conta", "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 3c1.66 0 3 1.34 3 3s-1.34 3-3 3-3-1.34-3-3 1.34-3 3-3zm0 14.2a7.2 7.2 0 0 1-6-3.22c.03-1.99 4-3.08 6-3.08 1.99 0 5.97 1.09 6 3.08a7.2 7.2 0 0 1-6 3.22z")
    val AtualizarSite = icone("atualizar", "M17.65 6.35A7.958 7.958 0 0 0 12 4c-4.42 0-7.99 3.58-7.99 8s3.57 8 7.99 8c3.73 0 6.84-2.55 7.73-6h-2.08A5.99 5.99 0 0 1 12 18c-3.31 0-6-2.69-6-6s2.69-6 6-6c1.66 0 3.14.69 4.22 1.78L13 11h7V4l-2.35 2.35z")
    val EditarSite = icone("editar", "M3 17.25V21h3.75L17.81 9.94l-3.75-3.75L3 17.25zM20.71 7.04a.996.996 0 0 0 0-1.41l-2.34-2.34a.996.996 0 0 0-1.41 0l-1.83 1.83 3.75 3.75 1.83-1.83z")
    val LixeiraSite = icone("lixeira", "M6 19c0 1.1.9 2 2 2h8c1.1 0 2-.9 2-2V7H6v12zM19 4h-3.5l-1-1h-5l-1 1H5v2h14V4z")
    val EstrelaSite = icone("estrela", "M12 17.27L18.18 21l-1.64-7.03L22 9.24l-7.19-.61L12 2 9.19 8.63 2 9.24l5.46 4.73L5.82 21z")
    /** Busca com IA (✨): uma estrela grande e duas pequenas. */
    val Ia = icone(
        "ia", "M10,3 L11.9,8.6 L17.5,10.5 L11.9,12.4 L10,18 L8.1,12.4 L2.5,10.5 L8.1,8.6 Z",
        "M18.5,14 L19.4,16.6 L22,17.5 L19.4,18.4 L18.5,21 L17.6,18.4 L15,17.5 L17.6,16.6 Z",
        "M18.5,2.5 L19.1,4.4 L21,5 L19.1,5.6 L18.5,7.5 L17.9,5.6 L16,5 L17.9,4.4 Z",
    )
}
