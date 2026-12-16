package com.thenikito.streamplay

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Top 10 da semana (igual ao site). Quem conta é o servidor do Pix (playger-pix, top10.js): quantas contas assistiram
 * cada filme e série nos últimos 7 dias, pelo "continuar assistindo" que o PC, o Android e o site sincronizam. Chega só
 * a lista de chaves ("mv:…", "sr:…", as mesmas do app), atualizada a cada 3 horas; o site entrega em /top10.json.
 */
object Top10 {
    /** Só muda nos testes (versão de depuração aberta com o extra "top10_url"). */
    var url = "http://assistir.tv.streamplaybr.com/top10.json"

    class Dados(val filmes: List<String>, val series: List<String>, val geral: List<String>)

    /** Baixa o Top 10 (null = não deu agora; tenta de novo mais tarde). */
    suspend fun baixar(): Dados? = withContext(Dispatchers.IO) {
        try {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 15000
                c.readTimeout = 15000
                c.useCaches = false
                if (c.responseCode !in 200..299) return@withContext null
                val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                fun l(n: String): List<String> {
                    val a: JSONArray = j.optJSONArray(n) ?: return emptyList()
                    return (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotEmpty() } }
                }
                Dados(l("filmes"), l("series"), l("geral"))
            } finally {
                c.disconnect()
            }
        } catch (_: Exception) {
            null
        }
    }

    /** Os 10 primeiros do Top que existem na lista deste cliente (quem tem lista própria pula o que não tem). */
    fun de(lib: Library, d: Dados?, kind: Kind?): List<Item> {
        if (d == null) return emptyList()
        val chaves = when (kind) { Kind.Movie -> d.filmes; Kind.Series -> d.series; else -> d.geral }
        val r = ArrayList<Item>()
        for (k in chaves) {
            val it = lib.get(k) ?: continue
            if (it.kind == Kind.Movie || it.kind == Kind.Series) r.add(it)
            if (r.size == 10) break
        }
        return r
    }
}
