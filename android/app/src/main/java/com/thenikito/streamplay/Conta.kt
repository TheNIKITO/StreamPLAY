package com.thenikito.streamplay

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.text.NumberFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Login dos clientes pelo painel PLAYGER (Firebase), igual ao Conta.cs do PC. Para cada cliente, o painel grava no
 * Firestore o documento acessos/{sha256("playger-acesso|login|senha")}. O app só encontra o documento sabendo login
 * e senha, e o documento diz se a conta está ativa e a partir de que dia o acesso bloqueia por falta de pagamento.
 * A data usada é a do servidor.
 */
object Conta {
    const val PROJETO = "playger-svect"
    const val CHAVE_API = "AIzaSyDhFrw8OFoCfSqptvuW1irLmpPgjegBLSo" // chave pública do app web do Firebase (não é segredo)
    private const val BASE = "https://firestore.googleapis.com/v1/projects/$PROJETO/databases/(default)/documents/acessos/"

    /** Só muda nos testes (versão de depuração aberta com o extra "playger_url": servidor falso no PC). */
    var base = BASE

    enum class Estado { Liberado, Bloqueado, Invalido, SemConexao }

    class Acesso(
        val login: String?,
        val nome: String?,
        val plano: String?,
        val negocio: String?,
        val pix: String?,
        val ativo: Boolean,
        val manual: Boolean,
        val bloqueiaEm: Int?,
        val liberadoAte: Int?,
        val faturaVenc: Int?,
        val faturaValor: Double?,
        /** Limite de aparelhos (0 = sem limite). */
        val limite: Int = 0,
        /** Link da lista que o painel entrega com o login (vazio = o cliente escolhe no app). */
        val lista: String? = null,
        /** Servidor do Pix automático (vazio = desligado no painel). */
        val pixUrl: String? = null,
        /** Cadastro pelo site com teste grátis (null = cliente normal). */
        var teste: Teste? = null,
        /** Área do cliente: a próxima fatura que o painel vai criar, o valor e o ciclo do plano (meses por fatura). */
        val proxVenc: Int? = null,
        val valor: Double? = null,
        val ciclo: Int = 1,
    )

    /**
     * Teste grátis (cadastro pelo site): [fim] em ms (null = ainda não começou: começa ao abrir o app);
     * [cortado] = o aparelho já tinha sido usado no teste de outra conta; [url] = servidor do PLAYGER que inicia o teste.
     */
    data class Teste(val horas: Double, val fim: Long?, val cortado: Boolean, val bloq: Boolean, val url: String?)

    /**
     * Pix automático: o QR Code (PNG em base64) e o "copia e cola" do que o cliente deve. Pagando adiantado pela área
     * do cliente: [meses] pagos, [ate] = até quando fica em dia, [expira] = até quando o Pix vale (ms).
     */
    class Pix(
        val pendente: Boolean, val valor: Double, val faturas: Int, val copia: String?, val qr: String?,
        val meses: Int = 0, val ate: Int? = null, val expira: Long = 0,
    )

    /** O servidor do Pix respondeu com um erro (a mensagem dele é para o cliente). */
    class ErroPix(msg: String) : IOException(msg)

    /**
     * Pede ao servidor do Pix (Mercado Pago) o Pix do que está em aberto (ou, com [meses] = 1, 3 ou 6, o de pagar esses
     * meses adiantado, pela área do cliente). Erro: IOException com a mensagem do servidor.
     */
    suspend fun pix(url: String, acesso: String, meses: Int = 0): Pix = withContext(Dispatchers.IO) {
        val corpo = JSONObject().put("acesso", acesso)
        if (meses > 0) corpo.put("meses", meses)
        val j = postarPix(url, "/pix", corpo, 25000, "Não foi possível gerar o Pix agora.")
        fun s(n: String) = if (j.isNull(n)) null else j.optString(n).ifEmpty { null }
        Pix(
            j.optBoolean("pendente"), j.optDouble("valor", 0.0), j.optInt("faturas", 1), s("copia"), s("qr"),
            j.optInt("meses", 0), Dia.parse(s("ate")), j.optLong("expira", 0),
        )
    }

    /** Uma opção de "pagar adiantado": quantos meses, quanto fica e até quando o cliente fica em dia. */
    class Opcao(val meses: Int, val valor: Double, val faturas: Int, val ate: Int?)
    class Renovacao(val teste: Boolean, val ciclo: Int, val valor: Double, val proxVenc: Int?, val opcoes: List<Opcao>)

    /** Área do cliente: quanto fica pagar 1, 3 ou 6 meses e até quando fica em dia (o servidor do Pix calcula). */
    suspend fun renovar(url: String, acesso: String): Renovacao = withContext(Dispatchers.IO) {
        val j = postarPix(url, "/renovar", JSONObject().put("acesso", acesso), 20000, "Não foi possível consultar os planos agora.")
        val ops = ArrayList<Opcao>()
        j.optJSONArray("opcoes")?.let { a ->
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { o ->
                ops.add(Opcao(o.optInt("meses"), o.optDouble("valor", 0.0), o.optInt("faturas", 1), Dia.parse(if (o.isNull("ate")) null else o.optString("ate"))))
            }
        }
        Renovacao(
            j.optBoolean("teste"), j.optInt("ciclo", 1).coerceAtLeast(1), j.optDouble("valor", 0.0),
            Dia.parse(if (j.isNull("proxVenc")) null else j.optString("proxVenc")), ops.filter { it.meses > 0 },
        )
    }

    private fun postarPix(url: String, caminho: String, corpo: JSONObject, espera: Int, falha: String): JSONObject {
        val c = URL(url.trimEnd('/') + caminho).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000
            c.readTimeout = espera
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(corpo.toString().toByteArray()) }
            val codigo = c.responseCode
            val txt = (if (codigo in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            val j = try { JSONObject(txt) } catch (_: Exception) { JSONObject() }
            if (codigo !in 200..299) throw ErroPix(if (j.isNull("erro")) falha else j.optString("erro").ifEmpty { falha })
            return j
        } finally {
            c.disconnect()
        }
    }

    /** [aparelhos]: bloqueado porque o limite de aparelhos está cheio (não é falta de pagamento). */
    class Resultado(
        val estado: Estado, val titulo: String, val mensagem: String, val acesso: Acesso?, val hoje: Int, val aparelhos: Boolean = false,
    )

    fun idAcesso(login: String?, senha: String): String {
        val b = MessageDigest.getInstance("SHA-256")
            .digest(("playger-acesso|" + (login ?: "").trim().lowercase(Locale.ROOT) + "|" + senha).toByteArray(Charsets.UTF_8))
        return b.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    suspend fun verificar(id: String): Resultado = withContext(Dispatchers.IO) {
        val c: HttpURLConnection
        val codigo: Int
        try {
            c = URL("$base$id?key=$CHAVE_API").openConnection() as HttpURLConnection
            c.connectTimeout = 15000
            c.readTimeout = 15000
            codigo = c.responseCode
        } catch (_: IOException) {
            return@withContext Resultado(
                Estado.SemConexao, "Sem conexão", "Não consegui falar com o servidor. Verifique a internet e tente de novo.",
                null, Dia.hoje(),
            )
        }
        try {
            val agora = if (c.date > 0) c.date else System.currentTimeMillis()
            val hoje = Dia.de(agora)
            if (codigo == 404)
                return@withContext Resultado(Estado.Invalido, "Login ou senha incorretos", "Confira o login e a senha que você recebeu.", null, hoje)
            if (codigo !in 200..299)
                return@withContext Resultado(
                    Estado.SemConexao, "Servidor indisponível",
                    "O servidor não respondeu direito (erro $codigo). Tente de novo daqui a pouco.", null, hoje,
                )
            val r = try {
                val a = ler(c.inputStream.bufferedReader().use { it.readText() })
                iniciarTeste(id, a, agora)
                avaliar(a, hoje, agora)
            } catch (_: Exception) {
                return@withContext Resultado(Estado.SemConexao, "Resposta inválida", "Não entendi a resposta do servidor. Tente de novo daqui a pouco.", null, hoje)
            }
            if (r.estado == Estado.Liberado) conferirAparelhos(id, r) else r
        } finally {
            c.disconnect()
        }
    }

    // ---------- teste grátis (cadastro pelo site; igual ao Conta.cs do PC) ----------
    // Enquanto o teste não acabou, o app avisa o servidor do PLAYGER a cada conferência: na primeira vez o teste
    // começa (as horas contam a partir daí) e o aparelho fica marcado com esta conta. Se este aparelho já foi usado
    // no teste de outra conta, o servidor encerra o teste na hora. O servidor só recebe um hash do ID do aparelho.

    /** Hash do ID forte deste aparelho (definido ao abrir o app; veja [definirIdForte]). */
    var idForte: String? = null

    /**
     * ANDROID_ID: não muda ao desinstalar e instalar de novo (o APK sai sempre com a mesma assinatura); só muda
     * restaurando de fábrica. IDs vazios ou de fábrica repetidos caem no código desta instalação do app.
     */
    fun definirIdForte(androidId: String?, doApp: String) {
        val a = androidId?.trim()?.lowercase(Locale.ROOT)
        val bruto = if (a != null && a.length >= 8 && a != "9774d56d682e549c" && a.any { it != '0' }) "android:$a" else "app:$doApp"
        idForte = MessageDigest.getInstance("SHA-256").digest("streamplay-aparelho|$bruto".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun iniciarTeste(id: String, a: Acesso, agora: Long) {
        val t = a.teste ?: return
        val aparelho = idForte ?: return
        if (t.bloq || !a.ativo || t.url.isNullOrBlank() || (t.fim != null && t.fim <= agora)) return
        try {
            val c = URL(t.url.trimEnd('/') + "/teste").openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 15000
                c.readTimeout = 20000
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                c.outputStream.use { it.write(JSONObject().put("acesso", id).put("aparelho", aparelho).put("nome", nomeAparelho).toString().toByteArray(Charsets.UTF_8)) }
                if (c.responseCode !in 200..299) return
                val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                if (!j.optBoolean("teste")) return
                a.teste = t.copy(fim = if (j.isNull("fim")) null else j.optLong("fim"), cortado = j.optBoolean("cortado"))
            } finally {
                c.disconnect()
            }
        } catch (_: Exception) {
        }
    }

    // ---------- limite de aparelhos (igual ao Conta.cs do PC) ----------
    // Cada aparelho se registra em acessos/{id}/aparelhos/{aid} com um nome ("TV – Xiaomi MiBox") e a hora do servidor.
    // Quem não aparece há 30 dias deixa de contar. Com o limite cheio, um aparelho novo não entra até o painel remover
    // um antigo. Se a conferência falhar (sem internet, servidor fora), o aparelho não é barrado por isso.

    private const val DIA = 24 * 60 * 60 * 1000L
    private const val INATIVO = 30 * DIA
    private const val RENOVAR_CADA = DIA / 2
    private const val CONFERIR_CADA = DIA / 24   // a conta é conferida a cada 15 min; os aparelhos, menos
    private var aparelhosOk: String? = null
    private var aparelhosEm = 0L

    /** Nome e tipo deste aparelho no painel (definidos ao abrir o app). */
    var nomeAparelho = "Celular"
    var tipoAparelho = "celular"

    fun definirAparelho(tv: Boolean, fabricante: String?, modelo: String?) {
        tipoAparelho = if (tv) "tv" else "celular"
        val m = (modelo ?: "").trim()
        val f = (fabricante ?: "").trim().replaceFirstChar { it.uppercase() }
        val nome = if (f.isEmpty() || m.startsWith(f, ignoreCase = true)) m else "$f $m".trim()
        nomeAparelho = ((if (tv) "TV" else "Celular") + if (nome.isNotBlank()) " – $nome" else "").take(80)
    }

    class Aparelho(val id: String, val nome: String, val visto: Long, val hw: String? = null)

    private fun conferirAparelhos(id: String, r: Resultado): Resultado {
        if (aparelhosOk == id && System.currentTimeMillis() - aparelhosEm < CONFERIR_CADA) return r
        try {
            val c = URL("$base$id/aparelhos?pageSize=300&key=$CHAVE_API").openConnection() as HttpURLConnection
            c.connectTimeout = 15000
            c.readTimeout = 15000
            val todos: List<Aparelho>
            val agora: Long
            try {
                if (c.responseCode !in 200..299) return r
                agora = if (c.date > 0) c.date else System.currentTimeMillis()
                todos = lerAparelhos(c.inputStream.bufferedReader().use { it.readText() })
            } finally {
                c.disconnect()
            }
            val eu = Store.meuAparelho()
            val meu = todos.firstOrNull { it.id == eu }
            val ativos = todos.filter { agora - it.visto < INATIVO }
            val limite = r.acesso?.limite ?: 0
            if (limite > 0 && ativos.none { it.id == eu } && ativos.size >= limite) {
                val negocio = r.acesso?.negocio
                val contato = if (negocio.isNullOrBlank()) "o suporte" else negocio
                fun qtd(n: Int) = if (n == 1) "1 aparelho" else "$n aparelhos"
                val nomes = ativos.sortedByDescending { it.visto }.joinToString(", ") { it.nome }
                aparelhosOk = null
                return Resultado(
                    Estado.Bloqueado, "Limite de aparelhos atingido",
                    "Este login já está em uso em ${qtd(ativos.size)} ($nomes) e o seu plano permite ${qtd(limite)}. " +
                        "Para assistir aqui, peça para $contato liberar um aparelho.",
                    r.acesso, r.hoje, aparelhos = true,
                )
            }
            if (meu == null || agora - meu.visto > RENOVAR_CADA || meu.nome != nomeAparelho || (idForte != null && meu.hw != idForte))
                if (!registrar(id, eu)) return r   // não conseguiu anotar: confere de novo na próxima
            aparelhosOk = id
            aparelhosEm = System.currentTimeMillis()
        } catch (_: Exception) {
        }
        return r
    }

    // Grava o registro deste aparelho com a hora do servidor (as regras do Firestore só aceitam assim).
    // soSeExiste: só renova um registro que já existe (o sinal de online não recria um aparelho removido no painel).
    // comOnline = false: sem os campos "online" e "hw" (regras antigas do PLAYGER recusam com 403; aí grava como antes).
    // hw = hash do ID forte do aparelho: o teste grátis de outra conta neste aparelho é cortado (veja definirIdForte).
    private fun registrar(id: String, eu: String, online: Boolean = true, soSeExiste: Boolean = false, comOnline: Boolean = true): Boolean {
        val raiz = base.trimEnd('/').substringBeforeLast('/')   // .../documents
        val campos = JSONObject()
            .put("nome", JSONObject().put("stringValue", nomeAparelho))
            .put("tipo", JSONObject().put("stringValue", tipoAparelho))
        if (comOnline) {
            campos.put("online", JSONObject().put("booleanValue", online))
            idForte?.let { campos.put("hw", JSONObject().put("stringValue", it)) }
        }
        val escrita = JSONObject()
            .put("update", JSONObject().put("name", "projects/$PROJETO/databases/(default)/documents/acessos/$id/aparelhos/$eu").put("fields", campos))
            .put("updateTransforms", JSONArray().put(JSONObject().put("fieldPath", "visto").put("setToServerValue", "REQUEST_TIME")))
        if (soSeExiste) escrita.put("currentDocument", JSONObject().put("exists", true))
        val corpo = JSONObject().put("writes", JSONArray().put(escrita)).toString().toByteArray(Charsets.UTF_8)
        val c = URL("$raiz:commit?key=$CHAVE_API").openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 15000
            c.readTimeout = 15000
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.outputStream.use { it.write(corpo) }
            val codigo = c.responseCode
            if (codigo == 403 && comOnline) registrar(id, eu, online, soSeExiste, comOnline = false) else codigo in 200..299
        } finally {
            c.disconnect()
        }
    }

    // ---------- área do cliente: os aparelhos da conta, tirar um aparelho e o avatar ----------

    /** Um aparelho na área do cliente: [eu] = este aparelho; [online] = com o app aberto agora. */
    class ApConta(val id: String, val nome: String, val tipo: String, val visto: Long, val online: Boolean, val eu: Boolean)

    /** Os aparelhos que contam no limite (vistos nos últimos 30 dias), este primeiro. Erro: IOException. */
    suspend fun listarAparelhos(id: String): List<ApConta> = withContext(Dispatchers.IO) {
        val c = URL("$base$id/aparelhos?pageSize=300&key=$CHAVE_API").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000
            c.readTimeout = 15000
            if (c.responseCode !in 200..299) throw IOException("Não consegui ver os aparelhos agora.")
            val agora = if (c.date > 0) c.date else System.currentTimeMillis()
            val eu = Store.meuAparelho()
            val docs = JSONObject(c.inputStream.bufferedReader().use { it.readText() }).optJSONArray("documents")
            val l = ArrayList<ApConta>()
            if (docs != null) for (i in 0 until docs.length()) {
                val d = docs.getJSONObject(i)
                val f = d.optJSONObject("fields") ?: continue
                val visto = f.optJSONObject("visto")?.optString("timestampValue")?.let { instante(it) } ?: 0L
                if (agora - visto >= INATIVO) continue
                val aid = d.getString("name").substringAfterLast('/')
                l.add(ApConta(aid, texto(f, "nome") ?: "Aparelho", texto(f, "tipo") ?: "pc", visto, bool(f, "online") && agora - visto < 11 * 60_000L, aid == eu))
            }
            l.sortedWith(compareByDescending<ApConta> { it.eu }.thenByDescending { it.visto })
        } finally {
            c.disconnect()
        }
    }

    /** Tira um aparelho da conta (as regras do Firestore não deixam em conta de teste grátis). Erro: IOException com a mensagem. */
    suspend fun removerAparelho(id: String, aid: String) = withContext(Dispatchers.IO) {
        val c = URL("$base$id/aparelhos/$aid?key=$CHAVE_API").openConnection() as HttpURLConnection
        val codigo = try {
            c.connectTimeout = 15000
            c.readTimeout = 15000
            c.requestMethod = "DELETE"
            c.responseCode
        } catch (_: IOException) {
            -1
        } finally {
            c.disconnect()
        }
        if (codigo !in 200..299) throw IOException(if (codigo == 403) "Esta conta não pode remover aparelhos." else "Não consegui remover agora. Tente de novo.")
        if (aparelhosOk == id) aparelhosOk = null   // confere de novo na próxima vez
    }

    // avatar: acessos/{id}/sync/perfil = { av, at } (o mesmo do site: "iniciais" = nenhum)
    suspend fun lerAvatar(id: String): String? = withContext(Dispatchers.IO) {
        try {
            val c = URL("$base$id/sync/perfil?key=$CHAVE_API").openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 15000
                c.readTimeout = 15000
                if (c.responseCode !in 200..299) return@withContext null
                JSONObject(c.inputStream.bufferedReader().use { it.readText() }).optJSONObject("fields")?.let { texto(it, "av") }
            } finally {
                c.disconnect()
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun gravarAvatar(id: String, av: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val raiz = base.trimEnd('/').substringBeforeLast('/')   // .../documents
            val escrita = JSONObject()
                .put("update", JSONObject().put("name", "projects/$PROJETO/databases/(default)/documents/acessos/$id/sync/perfil")
                    .put("fields", JSONObject().put("av", JSONObject().put("stringValue", av))))
                .put("updateTransforms", JSONArray().put(JSONObject().put("fieldPath", "at").put("setToServerValue", "REQUEST_TIME")))
            val corpo = JSONObject().put("writes", JSONArray().put(escrita)).toString().toByteArray(Charsets.UTF_8)
            val c = URL("$raiz:commit?key=$CHAVE_API").openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 15000
                c.readTimeout = 15000
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                c.outputStream.use { it.write(corpo) }
                c.responseCode in 200..299
            } finally {
                c.disconnect()
            }
        } catch (_: Exception) {
            false
        }
    }

    // ---------- online (igual ao Conta.cs do PC) ----------
    // Com o app na frente, o aparelho avisa a cada 5 min que está online (o painel mostra na aba "Online");
    // ao sair do app, avisa que saiu. Quem para de avisar (caiu, sem internet) vira offline sozinho no painel.

    /** Avisa o painel que este aparelho está (ou deixou de estar) com o app aberto. Bloqueia: chame fora da thread principal. */
    fun sinal(id: String, online: Boolean) {
        try {
            registrar(id, Store.meuAparelho(), online, soSeExiste = true)
        } catch (_: Exception) {
        }
    }

    fun lerAparelhos(json: String): List<Aparelho> {
        val docs = JSONObject(json).optJSONArray("documents") ?: return emptyList()
        val l = ArrayList<Aparelho>()
        for (i in 0 until docs.length()) {
            val d = docs.getJSONObject(i)
            val f = d.optJSONObject("fields") ?: continue
            val visto = f.optJSONObject("visto")?.optString("timestampValue")?.let { instante(it) } ?: 0L
            l.add(Aparelho(d.getString("name").substringAfterLast('/'), texto(f, "nome") ?: "Aparelho", visto, texto(f, "hw")))
        }
        return l
    }

    private val INSTANTE_RX = Regex("""^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):(\d{2})(?:\.(\d+))?Z$""")

    /** "2026-10-27T18:45:17.681Z" em milissegundos (sem java.time, que só existe a partir do Android 8). */
    fun instante(s: String): Long? {
        val m = INSTANTE_RX.find(s) ?: return null
        val g = m.groupValues
        val c = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        c.clear()
        c.set(g[1].toInt(), g[2].toInt() - 1, g[3].toInt(), g[4].toInt(), g[5].toInt(), g[6].toInt())
        val ms = if (g[7].isEmpty()) 0 else (g[7] + "00").substring(0, 3).toInt()
        return c.timeInMillis + ms
    }

    /** Mesma regra do painel: desativado, bloqueio manual, teste grátis ou fatura vencida além da tolerância. */
    fun avaliar(a: Acesso, hoje: Int, agora: Long = System.currentTimeMillis()): Resultado {
        val contato = if (a.negocio.isNullOrBlank()) "o suporte" else a.negocio
        if (!a.ativo) return Resultado(Estado.Bloqueado, "Conta desativada", "Esta conta está desativada. Fale com $contato.", a, hoje)
        if (a.manual) return Resultado(Estado.Bloqueado, "Acesso bloqueado", "Seu acesso está bloqueado. Fale com $contato.", a, hoje)
        a.teste?.let { t ->
            val fim = t.fim ?: return Resultado(Estado.SemConexao, "Não consegui iniciar o seu teste", "Verifique a internet e tente de novo daqui a pouco.", a, hoje)
            if (agora < fim) return Resultado(Estado.Liberado, "", "", a, hoje)
            val plano = if (a.plano.isNullOrBlank()) "mensal" else a.plano.lowercase(Locale("pt", "BR"))
            val motivo = if (t.cortado) "Este aparelho já foi usado no teste grátis de outra conta, então o teste desta conta foi encerrado."
            else "Seu teste grátis de ${horas(t.horas)} terminou."
            return Resultado(
                Estado.Bloqueado, "Seu teste grátis acabou",
                "$motivo Para continuar assistindo, pague o Pix de ${dinheiro(a.faturaValor)} (plano $plano). Assim que o pagamento for confirmado, o acesso volta na hora.",
                a, hoje,
            )
        }
        val liberado = a.liberadoAte != null && a.liberadoAte >= hoje
        if (a.bloqueiaEm != null && hoje >= a.bloqueiaEm && !liberado) {
            val msg = (if (a.faturaVenc != null) "Sua fatura de ${dinheiro(a.faturaValor)} venceu em ${Dia.fmt(a.faturaVenc)}." else "Há uma fatura em aberto.") +
                " Assim que o pagamento for confirmado, o acesso volta na hora."
            return Resultado(Estado.Bloqueado, "Acesso bloqueado por falta de pagamento", msg, a, hoje)
        }
        return Resultado(Estado.Liberado, "", "", a, hoje)
    }

    /** Lembrete de vencimento para mostrar depois de entrar (ou null). */
    fun aviso(r: Resultado?): String? {
        r?.acesso?.teste?.fim?.let { return "Teste grátis: vai até ${quandoAcaba(it)}." }
        val v = r?.acesso?.faturaVenc ?: return null
        val valor = dinheiro(r.acesso.faturaValor)
        val d = Dia.dias(r.hoje, v)
        return when {
            d < 0 -> "Sua fatura de $valor venceu em ${Dia.fmtCurto(v)}. Pague para não perder o acesso."
            d == 0 -> "Sua fatura de $valor vence hoje."
            d <= 3 -> "Sua fatura de $valor vence em $d dia${if (d > 1) "s" else ""} (${Dia.fmtCurto(v)})."
            else -> null
        }
    }

    fun dinheiro(v: Double?): String = NumberFormat.getCurrencyInstance(Locale("pt", "BR")).format(v ?: 0.0)

    private fun horas(h: Double) = if (h == Math.floor(h)) "${h.toInt()} hora${if (h.toInt() == 1) "" else "s"}" else "${"%.1f".format(Locale("pt", "BR"), h)} horas"

    /** "hoje às 21:40", "amanhã às 02:10" ou "05/11 às 21:40" (no horário do aparelho). */
    fun quandoAcaba(fim: Long, agora: Long = System.currentTimeMillis()): String {
        val c = Calendar.getInstance().apply { timeInMillis = fim }
        val dias = Dia.dias(Dia.de(agora), Dia.de(fim))
        val dia = when (dias) { 0 -> "hoje"; 1 -> "amanhã"; else -> "%02d/%02d".format(c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1) }
        return "$dia às %02d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
    }

    // ---------- leitura do documento no formato da API REST do Firestore ----------

    fun ler(json: String): Acesso {
        val f = JSONObject(json).getJSONObject("fields")
        val fatura = f.optJSONObject("fatura")?.optJSONObject("mapValue")?.optJSONObject("fields")
        val teste = f.optJSONObject("teste")?.optJSONObject("mapValue")?.optJSONObject("fields")?.let { t ->
            Teste(numero(t, "horas") ?: 0.0, numero(t, "fim")?.toLong(), !texto(t, "cortado").isNullOrEmpty(), bool(t, "bloq"), texto(t, "url"))
        }
        return Acesso(
            login = texto(f, "login"),
            nome = texto(f, "nome"),
            plano = texto(f, "plano"),
            negocio = texto(f, "negocio"),
            pix = texto(f, "pix"),
            ativo = bool(f, "ativo"),
            // conta de teste: "manual" vem true só para os apps antigos; o bloqueio de verdade é o teste.bloq
            manual = teste?.bloq ?: bool(f, "manual"),
            bloqueiaEm = Dia.parse(texto(f, "bloqueiaEm")),
            liberadoAte = Dia.parse(texto(f, "liberadoAte")),
            faturaVenc = fatura?.let { Dia.parse(texto(it, "venc")) },
            faturaValor = fatura?.let { numero(it, "valor") },
            limite = numero(f, "limite")?.toInt() ?: 0,
            lista = texto(f, "lista"),
            pixUrl = texto(f, "pixUrl"),
            teste = teste,
            proxVenc = Dia.parse(texto(f, "proxVenc")),
            valor = numero(f, "valor"),
            ciclo = numero(f, "ciclo")?.toInt()?.takeIf { it > 0 } ?: 1,
        )
    }

    private fun texto(f: JSONObject, n: String): String? = f.optJSONObject(n)?.let { if (it.has("stringValue")) it.optString("stringValue") else null }
    private fun bool(f: JSONObject, n: String): Boolean = f.optJSONObject(n)?.optBoolean("booleanValue", false) ?: false
    private fun numero(f: JSONObject, n: String): Double? {
        val v = f.optJSONObject(n) ?: return null
        if (v.has("doubleValue")) return v.optDouble("doubleValue")
        if (v.has("integerValue")) return v.optString("integerValue").toDoubleOrNull()
        return null
    }
}
