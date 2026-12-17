using System.Globalization;
using System.Net;
using System.Net.Http;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;

namespace StreamPLAY;

/// <summary>
/// Login dos clientes pelo painel PLAYGER (Firebase). Para cada cliente, o painel grava no Firestore o documento
/// acessos/{sha256("playger-acesso|login|senha")}. O app só encontra o documento sabendo login e senha, e o
/// documento diz se a conta está ativa e a partir de que dia o acesso bloqueia por falta de pagamento — assim o
/// bloqueio acontece no dia certo mesmo que o painel fique dias sem ser aberto. A data usada é a do servidor.
/// </summary>
public static class Conta
{
    internal const string Projeto = "playger-svect";
    internal const string ChaveApi = "AIzaSyDhFrw8OFoCfSqptvuW1irLmpPgjegBLSo"; // chave pública do app web do Firebase (não é segredo)

    // STREAMPLAY_PLAYGER_URL só existe para testes (servidor local que responde como a API REST do Firestore)
    static readonly string TestUrl = Environment.GetEnvironmentVariable("STREAMPLAY_PLAYGER_URL");
    internal static readonly string Base = string.IsNullOrEmpty(TestUrl)
        ? $"https://firestore.googleapis.com/v1/projects/{Projeto}/databases/(default)/documents/acessos/"
        : TestUrl.TrimEnd('/') + "/";
    internal static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(15) };
    static readonly CultureInfo Br = new("pt-BR");

    public enum Estado { Liberado, Bloqueado, Invalido, SemConexao }

    public class Acesso
    {
        public string Login { get; init; }
        public string Nome { get; init; }
        public string Plano { get; init; }
        public string Negocio { get; init; }
        public string Pix { get; init; }
        public bool Ativo { get; init; }
        public bool Manual { get; init; }
        public DateTime? BloqueiaEm { get; init; }
        public DateTime? LiberadoAte { get; init; }
        public DateTime? FaturaVenc { get; init; }
        public double? FaturaValor { get; init; }
        public int Limite { get; init; }   // limite de aparelhos (0 = sem limite)
        public string Lista { get; init; }  // link da lista que o painel entrega com o login (vazio = o cliente escolhe)
        public string PixUrl { get; init; } // servidor do Pix automático (vazio = desligado no painel)
        public Teste Teste { get; set; }    // cadastro pelo site com teste grátis (null = cliente normal)
        // área do cliente: a próxima fatura que o painel vai criar, o valor e o ciclo do plano (meses por fatura)
        public DateTime? ProxVenc { get; init; }
        public double? Valor { get; init; }
        public int Ciclo { get; init; } = 1;
    }

    /// <summary>
    /// Teste grátis (cadastro pelo site): Fim = quando acaba (null = ainda não começou: começa ao abrir o app);
    /// Cortado = o aparelho já tinha sido usado no teste de outra conta; Url = servidor do PLAYGER que inicia o teste.
    /// </summary>
    public record Teste(double Horas, DateTimeOffset? Fim, bool Cortado, bool Bloq, string Url);

    /// <summary>
    /// Pix automático: o QR Code (PNG em base64) e o "copia e cola" do que o cliente deve. Pagando adiantado pela área
    /// do cliente: Meses pagos, Ate = até quando fica em dia, Expira = até quando o Pix vale.
    /// </summary>
    public record Pix(bool Pendente, double Valor, int Faturas, string Copia, string Qr, int Meses = 0, DateTime? Ate = null, DateTimeOffset? Expira = null);

    /// <summary>O servidor do Pix respondeu com um erro (a mensagem dele é para o cliente).</summary>
    public class ErroPix(string msg) : InvalidOperationException(msg);

    /// <summary>
    /// Pede ao servidor do Pix (Mercado Pago) o Pix do que está em aberto (ou, com meses = 1, 3 ou 6, o de pagar esses
    /// meses adiantado, pela área do cliente). Erro: ErroPix com a mensagem do servidor.
    /// </summary>
    public static async Task<Pix> PixAsync(string url, string acessoId, int meses = 0, CancellationToken ct = default)
    {
        object corpo = meses > 0 ? new { acesso = acessoId, meses } : new { acesso = acessoId };
        using var doc = await PostarPix(url, "/pix", corpo, "Não foi possível gerar o Pix agora.", ct);
        var j = doc.RootElement;
        return new(Sim(j, "pendente"), Num(j, "valor") ?? 0, (int)(Num(j, "faturas") ?? 1), Str(j, "copia"), Str(j, "qr"),
            (int)(Num(j, "meses") ?? 0), Dia(Str(j, "ate")), Num(j, "expira") is { } ms && ms > 0 ? DateTimeOffset.FromUnixTimeMilliseconds((long)ms) : null);
    }

    /// <summary>Uma opção de "pagar adiantado": quantos meses, quanto fica e até quando o cliente fica em dia.</summary>
    public record Opcao(int Meses, double Valor, int Faturas, DateTime? Ate);
    public record Renovacao(bool Teste, int Ciclo, double Valor, DateTime? ProxVenc, List<Opcao> Opcoes);

    /// <summary>Área do cliente: quanto fica pagar 1, 3 ou 6 meses e até quando fica em dia (o servidor do Pix calcula).</summary>
    public static async Task<Renovacao> RenovarAsync(string url, string acessoId, CancellationToken ct = default)
    {
        using var doc = await PostarPix(url, "/renovar", new { acesso = acessoId }, "Não foi possível consultar os planos agora.", ct);
        var j = doc.RootElement;
        var ops = new List<Opcao>();
        if (j.TryGetProperty("opcoes", out var a) && a.ValueKind == JsonValueKind.Array)
            foreach (var o in a.EnumerateArray())
                if (o.ValueKind == JsonValueKind.Object && (int)(Num(o, "meses") ?? 0) is var m && m > 0)
                    ops.Add(new(m, Num(o, "valor") ?? 0, (int)(Num(o, "faturas") ?? 1), Dia(Str(o, "ate"))));
        return new(Sim(j, "teste"), Math.Max(1, (int)(Num(j, "ciclo") ?? 1)), Num(j, "valor") ?? 0, Dia(Str(j, "proxVenc")), ops);
    }

    static async Task<JsonDocument> PostarPix(string url, string caminho, object corpo, string falha, CancellationToken ct)
    {
        HttpResponseMessage resp;
        try
        {
            using var c = new CancellationTokenSource(TimeSpan.FromSeconds(25));
            using var junto = CancellationTokenSource.CreateLinkedTokenSource(ct, c.Token);
            resp = await PixHttp.PostAsync(url.TrimEnd('/') + caminho,
                new StringContent(JsonSerializer.Serialize(corpo), Encoding.UTF8, "application/json"), junto.Token);
        }
        catch (Exception ex) when (ex is HttpRequestException or TaskCanceledException) { throw new ErroPix(falha); }
        using (resp)
        {
            JsonDocument doc;
            try { doc = JsonDocument.Parse(await resp.Content.ReadAsStringAsync(ct)); }
            catch (JsonException) { throw new ErroPix(falha); }
            if (resp.IsSuccessStatusCode && doc.RootElement.ValueKind == JsonValueKind.Object) return doc;
            var erro = doc.RootElement.ValueKind == JsonValueKind.Object ? Str(doc.RootElement, "erro") : null;
            doc.Dispose();
            throw new ErroPix(string.IsNullOrWhiteSpace(erro) ? falha : erro);
        }
    }

    // o servidor do Pix demora mais que o Firestore para responder (fala com o Mercado Pago)
    static readonly HttpClient PixHttp = new() { Timeout = TimeSpan.FromSeconds(30) };

    static string Str(JsonElement j, string n) => j.TryGetProperty(n, out var v) && v.ValueKind == JsonValueKind.String ? v.GetString() : null;
    static double? Num(JsonElement j, string n) => j.TryGetProperty(n, out var v) && v.ValueKind == JsonValueKind.Number ? v.GetDouble() : null;
    static bool Sim(JsonElement j, string n) => j.TryGetProperty(n, out var v) && v.ValueKind == JsonValueKind.True;
    static DateTime? Dia(string s) =>
        DateTime.TryParseExact(s, "yyyy-MM-dd", CultureInfo.InvariantCulture, DateTimeStyles.None, out var d) ? d : null;

    /// <param name="Aparelhos">bloqueado porque o limite de aparelhos está cheio (não é falta de pagamento)</param>
    public record Resultado(Estado Estado, string Titulo, string Mensagem, Acesso Acesso, DateTime Hoje, bool Aparelhos = false);

    public static string IdAcesso(string login, string senha) =>
        Convert.ToHexStringLower(SHA256.HashData(Encoding.UTF8.GetBytes("playger-acesso|" + (login ?? "").Trim().ToLowerInvariant() + "|" + senha)));

    public static async Task<Resultado> VerificarAsync(string id, CancellationToken ct = default)
    {
        HttpResponseMessage resp;
        try { resp = await Http.GetAsync(Base + id + "?key=" + ChaveApi, ct); }
        catch (Exception ex) when (ex is HttpRequestException or TaskCanceledException)
        {
            return new(Estado.SemConexao, "Sem conexão", "Não consegui falar com o servidor. Verifique a internet e tente de novo.", null, DateTime.Today);
        }
        using (resp)
        {
            var agora = resp.Headers.Date ?? DateTimeOffset.UtcNow;
            var hoje = agora.ToLocalTime().Date;
            if (resp.StatusCode == HttpStatusCode.NotFound)
                return new(Estado.Invalido, "Login ou senha incorretos", "Confira o login e a senha que você recebeu.", null, hoje);
            if (!resp.IsSuccessStatusCode)
                return new(Estado.SemConexao, "Servidor indisponível", $"O servidor não respondeu direito (erro {(int)resp.StatusCode}). Tente de novo daqui a pouco.", null, hoje);
            Resultado r;
            try
            {
                var a = Ler(await resp.Content.ReadAsStringAsync(ct));
                await IniciarTeste(id, a, agora, ct);
                r = Avaliar(a, hoje, agora);
            }
            catch (Exception ex)
            {
                App.Log(ex);
                return new(Estado.SemConexao, "Resposta inválida", "Não entendi a resposta do servidor. Tente de novo daqui a pouco.", null, hoje);
            }
            return r.Estado == Estado.Liberado ? await ConferirAparelhos(id, r, ct) : r;
        }
    }

    // ---------- teste grátis (cadastro pelo site) ----------
    // Enquanto o teste não acabou, o app avisa o servidor do PLAYGER a cada conferência: na primeira vez o teste
    // começa (as horas contam a partir daí) e o aparelho fica marcado com esta conta. Se este aparelho já foi usado
    // no teste de outra conta, o servidor encerra o teste na hora. O servidor só recebe um hash do ID do aparelho.

    static async Task IniciarTeste(string id, Acesso a, DateTimeOffset agora, CancellationToken ct)
    {
        if (a.Teste is not { Bloq: false } t || !a.Ativo || string.IsNullOrWhiteSpace(t.Url) || t.Fim is { } f && f <= agora) return;
        try
        {
            var corpo = JsonSerializer.Serialize(new { acesso = id, aparelho = IdAparelho.Hash, nome = NomeDoAparelho });
            using var resp = await Http.PostAsync(t.Url.TrimEnd('/') + "/teste", new StringContent(corpo, Encoding.UTF8, "application/json"), ct);
            if (!resp.IsSuccessStatusCode) return;
            using var doc = JsonDocument.Parse(await resp.Content.ReadAsStringAsync(ct));
            var j = doc.RootElement;
            if (!j.TryGetProperty("teste", out var tt) || tt.ValueKind != JsonValueKind.True) return;
            DateTimeOffset? fim = j.TryGetProperty("fim", out var fm) && fm.ValueKind == JsonValueKind.Number ? DateTimeOffset.FromUnixTimeMilliseconds(fm.GetInt64()) : null;
            a.Teste = t with { Fim = fim, Cortado = j.TryGetProperty("cortado", out var c) && c.ValueKind == JsonValueKind.True };
        }
        catch (Exception ex) when (ex is HttpRequestException or TaskCanceledException or JsonException) { }
    }

    // ---------- limite de aparelhos ----------
    // Cada aparelho se registra em acessos/{id}/aparelhos/{aid} com um nome ("PC – NOME-DO-PC") e a hora do servidor.
    // Quem não aparece há 30 dias deixa de contar. Com o limite cheio, um aparelho novo não entra até o painel remover
    // um antigo. Se a conferência falhar (sem internet, servidor fora), o aparelho não é barrado por isso.

    static readonly TimeSpan Inativo = TimeSpan.FromDays(30);
    static readonly TimeSpan RenovarCada = TimeSpan.FromHours(12);
    static readonly TimeSpan ConferirCada = TimeSpan.FromHours(1);   // a conta é conferida a cada 15 min; os aparelhos, menos
    static string _aparelhosOk;
    static DateTime _aparelhosEm;

    public record Aparelho(string Id, string Nome, DateTimeOffset Visto, string Hw = null, string Tipo = null, bool Online = false);

    public static string NomeDoAparelho => "PC – " + Environment.MachineName;

    static async Task<Resultado> ConferirAparelhos(string id, Resultado r, CancellationToken ct)
    {
        if (_aparelhosOk == id && DateTime.UtcNow - _aparelhosEm < ConferirCada) return r;
        try
        {
            using var resp = await Http.GetAsync(Base + id + "/aparelhos?pageSize=300&key=" + ChaveApi, ct);
            if (!resp.IsSuccessStatusCode) return r;
            var agora = resp.Headers.Date ?? DateTimeOffset.UtcNow;
            var todos = LerAparelhos(await resp.Content.ReadAsStringAsync(ct));
            var eu = Store.MeuAparelho();
            var meu = todos.FirstOrDefault(a => a.Id == eu);
            var ativos = todos.Where(a => agora - a.Visto < Inativo).ToList();
            int limite = r.Acesso.Limite;
            if (limite > 0 && !ativos.Any(a => a.Id == eu) && ativos.Count >= limite)
            {
                var contato = string.IsNullOrWhiteSpace(r.Acesso.Negocio) ? "o suporte" : r.Acesso.Negocio;
                var nomes = string.Join(", ", ativos.OrderByDescending(a => a.Visto).Select(a => a.Nome));
                string Qtd(int n) => n == 1 ? "1 aparelho" : $"{n} aparelhos";
                var msg = $"Este login já está em uso em {Qtd(ativos.Count)} ({nomes}) e o seu plano permite {Qtd(limite)}."
                          + $" Para assistir aqui, peça para {contato} liberar um aparelho.";
                _aparelhosOk = null;
                return r with { Estado = Estado.Bloqueado, Titulo = "Limite de aparelhos atingido", Mensagem = msg, Aparelhos = true };
            }
            if (meu == null || agora - meu.Visto > RenovarCada || meu.Nome != NomeDoAparelho || meu.Hw != IdAparelho.Hash)
                if (!await Registrar(id, eu, ct)) return r;   // não conseguiu anotar: confere de novo na próxima
            _aparelhosOk = id;
            _aparelhosEm = DateTime.UtcNow;
        }
        catch (Exception ex) when (ex is HttpRequestException or TaskCanceledException or JsonException or KeyNotFoundException or InvalidOperationException) { }
        return r;
    }

    // Grava o registro deste aparelho com a hora do servidor (as regras do Firestore só aceitam assim).
    // soSeExiste: só renova um registro que já existe (o sinal de online não recria um aparelho removido no painel).
    // comOnline = false: sem os campos "online" e "hw" (regras antigas do PLAYGER recusam com 403; aí grava como antes).
    // hw = hash do ID forte do aparelho: o teste grátis de outra conta neste aparelho é cortado (veja IdAparelho).
    static async Task<bool> Registrar(string id, string eu, CancellationToken ct, bool online = true, bool soSeExiste = false, bool comOnline = true)
    {
        var raiz = Base[..Base.TrimEnd('/').LastIndexOf('/')];   // .../documents
        var nome = $"projects/{Projeto}/databases/(default)/documents/acessos/{id}/aparelhos/{eu}";
        var campos = new Dictionary<string, object> { ["nome"] = new { stringValue = NomeDoAparelho }, ["tipo"] = new { stringValue = "pc" } };
        if (comOnline) { campos["online"] = new { booleanValue = online }; campos["hw"] = new { stringValue = IdAparelho.Hash }; }
        var escrita = new Dictionary<string, object>
        {
            ["update"] = new { name = nome, fields = campos },
            ["updateTransforms"] = new[] { new { fieldPath = "visto", setToServerValue = "REQUEST_TIME" } },
        };
        if (soSeExiste) escrita["currentDocument"] = new { exists = true };
        var corpo = JsonSerializer.Serialize(new { writes = new[] { escrita } });
        using var resp = await Http.PostAsync(raiz + ":commit?key=" + ChaveApi, new StringContent(corpo, Encoding.UTF8, "application/json"), ct);
        if (resp.StatusCode == HttpStatusCode.Forbidden && comOnline) return await Registrar(id, eu, ct, online, soSeExiste, comOnline: false);
        return resp.IsSuccessStatusCode;
    }

    // ---------- online ----------
    // Com o app aberto, o aparelho avisa a cada 5 min que está online (o painel mostra na aba "Online");
    // ao fechar, avisa que saiu. Quem para de avisar (caiu, sem internet) vira offline sozinho no painel.

    /// <summary>Avisa o painel que este aparelho está (ou deixou de estar) com o app aberto. Falhas são ignoradas.</summary>
    public static async Task SinalAsync(string id, bool online, CancellationToken ct = default)
    {
        if (string.IsNullOrEmpty(id)) return;
        try { await Registrar(id, Store.MeuAparelho(), ct, online, soSeExiste: true); }
        catch (Exception ex) when (ex is HttpRequestException or TaskCanceledException) { }
    }

    public static List<Aparelho> LerAparelhos(string json)
    {
        var l = new List<Aparelho>();
        using var doc = JsonDocument.Parse(json);
        if (!doc.RootElement.TryGetProperty("documents", out var docs)) return l;
        foreach (var d in docs.EnumerateArray())
        {
            var f = d.GetProperty("fields");
            var aid = d.GetProperty("name").GetString();
            aid = aid[(aid.LastIndexOf('/') + 1)..];
            var visto = Campo(f, "visto") is { } v && v.TryGetProperty("timestampValue", out var t)
                        && DateTimeOffset.TryParse(t.GetString(), CultureInfo.InvariantCulture, DateTimeStyles.AssumeUniversal, out var dt) ? dt : DateTimeOffset.MinValue;
            l.Add(new Aparelho(aid, Texto(f, "nome") ?? "Aparelho", visto, Texto(f, "hw"), Texto(f, "tipo"), Bool(f, "online")));
        }
        return l;
    }

    // ---------- área do cliente: os aparelhos da conta, tirar um aparelho e o avatar ----------

    /// <summary>Um aparelho na área do cliente: Eu = este PC; Online = com o app aberto agora.</summary>
    public record ApConta(string Id, string Nome, string Tipo, DateTimeOffset Visto, bool Online, bool Eu);

    /// <summary>Os aparelhos que contam no limite (vistos nos últimos 30 dias), este primeiro. Erro: InvalidOperationException.</summary>
    public static async Task<List<ApConta>> ListarAparelhosAsync(string id, CancellationToken ct = default)
    {
        HttpResponseMessage resp;
        try { resp = await Http.GetAsync(Base + id + "/aparelhos?pageSize=300&key=" + ChaveApi, ct); }
        catch (Exception ex) when (ex is HttpRequestException or TaskCanceledException) { throw new InvalidOperationException("Não consegui ver os aparelhos agora."); }
        using (resp)
        {
            if (!resp.IsSuccessStatusCode) throw new InvalidOperationException("Não consegui ver os aparelhos agora.");
            var agora = resp.Headers.Date ?? DateTimeOffset.UtcNow;
            var eu = Store.MeuAparelho();
            return LerAparelhos(await resp.Content.ReadAsStringAsync(ct))
                .Where(a => agora - a.Visto < Inativo)
                .Select(a => new ApConta(a.Id, a.Nome, a.Tipo ?? "pc", a.Visto, a.Online && agora - a.Visto < TimeSpan.FromMinutes(11), a.Id == eu))
                .OrderByDescending(a => a.Eu).ThenByDescending(a => a.Visto).ToList();
        }
    }

    /// <summary>Tira um aparelho da conta (as regras do Firestore não deixam em conta de teste grátis). Erro: a mensagem.</summary>
    public static async Task RemoverAparelhoAsync(string id, string aid, CancellationToken ct = default)
    {
        int codigo;
        try
        {
            using var resp = await Http.DeleteAsync(Base + id + "/aparelhos/" + aid + "?key=" + ChaveApi, ct);
            codigo = (int)resp.StatusCode;
        }
        catch (Exception ex) when (ex is HttpRequestException or TaskCanceledException) { codigo = -1; }
        if (codigo is < 200 or > 299)
            throw new InvalidOperationException(codigo == 403 ? "Esta conta não pode remover aparelhos." : "Não consegui remover agora. Tente de novo.");
        if (_aparelhosOk == id) _aparelhosOk = null;   // confere de novo na próxima vez
    }

    // avatar: acessos/{id}/sync/perfil = { av, at } (o mesmo do site e do Android: "iniciais" = nenhum)
    public static async Task<string> LerAvatarAsync(string id, CancellationToken ct = default)
    {
        try
        {
            using var resp = await Http.GetAsync(Base + id + "/sync/perfil?key=" + ChaveApi, ct);
            if (!resp.IsSuccessStatusCode) return null;
            using var doc = JsonDocument.Parse(await resp.Content.ReadAsStringAsync(ct));
            return doc.RootElement.TryGetProperty("fields", out var f) ? Texto(f, "av") : null;
        }
        catch (Exception ex) when (ex is HttpRequestException or TaskCanceledException or JsonException) { return null; }
    }

    public static async Task<bool> GravarAvatarAsync(string id, string av, CancellationToken ct = default)
    {
        try
        {
            var raiz = Base[..Base.TrimEnd('/').LastIndexOf('/')];   // .../documents
            var escrita = new Dictionary<string, object>
            {
                ["update"] = new { name = $"projects/{Projeto}/databases/(default)/documents/acessos/{id}/sync/perfil", fields = new { av = new { stringValue = av } } },
                ["updateTransforms"] = new[] { new { fieldPath = "at", setToServerValue = "REQUEST_TIME" } },
            };
            var corpo = JsonSerializer.Serialize(new { writes = new[] { escrita } });
            using var resp = await Http.PostAsync(raiz + ":commit?key=" + ChaveApi, new StringContent(corpo, Encoding.UTF8, "application/json"), ct);
            return resp.IsSuccessStatusCode;
        }
        catch (Exception ex) when (ex is HttpRequestException or TaskCanceledException) { return false; }
    }

    /// <summary>Mesma regra do painel: desativado, bloqueio manual, teste grátis ou fatura vencida além da tolerância.</summary>
    public static Resultado Avaliar(Acesso a, DateTime hoje, DateTimeOffset agora)
    {
        var contato = string.IsNullOrWhiteSpace(a.Negocio) ? "o suporte" : a.Negocio;
        if (!a.Ativo) return new(Estado.Bloqueado, "Conta desativada", $"Esta conta está desativada. Fale com {contato}.", a, hoje);
        if (a.Manual) return new(Estado.Bloqueado, "Acesso bloqueado", $"Seu acesso está bloqueado. Fale com {contato}.", a, hoje);
        if (a.Teste is { } t)
        {
            if (t.Fim is not { } fim)
                return new(Estado.SemConexao, "Não consegui iniciar o seu teste", "Verifique a internet e tente de novo daqui a pouco.", a, hoje);
            if (agora < fim) return new(Estado.Liberado, "", "", a, hoje);
            var plano = string.IsNullOrWhiteSpace(a.Plano) ? "mensal" : a.Plano.ToLowerInvariant();
            var motivo = t.Cortado
                ? "Este aparelho já foi usado no teste grátis de outra conta, então o teste desta conta foi encerrado."
                : $"Seu teste grátis de {t.Horas:0.#} horas terminou.";
            return new(Estado.Bloqueado, "Seu teste grátis acabou",
                $"{motivo} Para continuar assistindo, pague o Pix de {Dinheiro(a.FaturaValor)} (plano {plano}). Assim que o pagamento for confirmado, o acesso volta na hora.", a, hoje);
        }
        bool liberado = a.LiberadoAte is { } l && l >= hoje;
        if (a.BloqueiaEm is { } b && hoje >= b && !liberado)
        {
            var msg = (a.FaturaVenc is { } v ? $"Sua fatura de {Dinheiro(a.FaturaValor)} venceu em {v:dd/MM/yyyy}." : "Há uma fatura em aberto.")
                      + " Assim que o pagamento for confirmado, o acesso volta na hora.";
            return new(Estado.Bloqueado, "Acesso bloqueado por falta de pagamento", msg, a, hoje);
        }
        return new(Estado.Liberado, "", "", a, hoje);
    }

    /// <summary>Lembrete de vencimento para mostrar depois de entrar (ou null).</summary>
    public static string Aviso(Resultado r)
    {
        if (r?.Acesso?.Teste is { Fim: { } fim }) return $"Teste grátis: vai até {QuandoAcaba(fim)}.";
        if (r?.Acesso?.FaturaVenc is not { } v) return null;
        var valor = Dinheiro(r.Acesso.FaturaValor);
        int d = (v - r.Hoje).Days;
        if (d < 0) return $"Sua fatura de {valor} venceu em {v:dd/MM}. Pague para não perder o acesso.";
        if (d == 0) return $"Sua fatura de {valor} vence hoje.";
        if (d <= 3) return $"Sua fatura de {valor} vence em {d} dia{(d > 1 ? "s" : "")} ({v:dd/MM}).";
        return null;
    }

    public static string Dinheiro(double? v) => (v ?? 0).ToString("C", Br);

    /// <summary>"hoje às 21:40", "amanhã às 02:10" ou "05/11 às 21:40".</summary>
    public static string QuandoAcaba(DateTimeOffset fim)
    {
        var l = fim.ToLocalTime();
        var dia = l.Date == DateTime.Today ? "hoje" : l.Date == DateTime.Today.AddDays(1) ? "amanhã" : l.ToString("dd/MM", Br);
        return $"{dia} às {l:HH:mm}";
    }

    // ---------- leitura do documento no formato da API REST do Firestore ----------

    static Acesso Ler(string json)
    {
        using var doc = JsonDocument.Parse(json);
        var f = doc.RootElement.GetProperty("fields");
        JsonElement? fatura = Campo(f, "fatura") is { } fx && fx.TryGetProperty("mapValue", out var mv) && mv.TryGetProperty("fields", out var ff) ? ff : null;
        Teste teste = null;
        if (Campo(f, "teste") is { } tx && tx.TryGetProperty("mapValue", out var tm) && tm.TryGetProperty("fields", out var tf))
        {
            var fim = Numero(tf, "fim");
            teste = new(Numero(tf, "horas") ?? 0, fim is { } ms ? DateTimeOffset.FromUnixTimeMilliseconds((long)ms) : null,
                !string.IsNullOrEmpty(Texto(tf, "cortado")), Bool(tf, "bloq"), Texto(tf, "url"));
        }
        return new Acesso
        {
            Login = Texto(f, "login"),
            Nome = Texto(f, "nome"),
            Plano = Texto(f, "plano"),
            Negocio = Texto(f, "negocio"),
            Pix = Texto(f, "pix"),
            Ativo = Bool(f, "ativo"),
            // conta de teste: "manual" vem true só para os apps antigos; o bloqueio de verdade é o teste.bloq
            Manual = teste != null ? teste.Bloq : Bool(f, "manual"),
            BloqueiaEm = Data(f, "bloqueiaEm"),
            LiberadoAte = Data(f, "liberadoAte"),
            FaturaVenc = fatura is { } fa ? Data(fa, "venc") : null,
            FaturaValor = fatura is { } fb ? Numero(fb, "valor") : null,
            Limite = (int)(Numero(f, "limite") ?? 0),
            Lista = Texto(f, "lista"),
            PixUrl = Texto(f, "pixUrl"),
            Teste = teste,
            ProxVenc = Data(f, "proxVenc"),
            Valor = Numero(f, "valor"),
            Ciclo = Math.Max(1, (int)(Numero(f, "ciclo") ?? 1)),
        };
    }

    static JsonElement? Campo(JsonElement f, string nome) => f.TryGetProperty(nome, out var v) ? v : null;
    static string Texto(JsonElement f, string n) => Campo(f, n) is { } v && v.TryGetProperty("stringValue", out var s) ? s.GetString() : null;
    static bool Bool(JsonElement f, string n) => Campo(f, n) is { } v && v.TryGetProperty("booleanValue", out var b) && b.GetBoolean();
    static DateTime? Data(JsonElement f, string n) =>
        DateTime.TryParseExact(Texto(f, n), "yyyy-MM-dd", CultureInfo.InvariantCulture, DateTimeStyles.None, out var d) ? d : null;
    static double? Numero(JsonElement f, string n)
    {
        if (Campo(f, n) is not { } v) return null;
        if (v.TryGetProperty("doubleValue", out var d)) return d.GetDouble();
        if (v.TryGetProperty("integerValue", out var i) && double.TryParse(i.GetString(), NumberStyles.Any, CultureInfo.InvariantCulture, out var x)) return x;
        return null;
    }
}
