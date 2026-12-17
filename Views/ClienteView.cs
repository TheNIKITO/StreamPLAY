using System.Globalization;
using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Shapes;
using Path = System.Windows.Shapes.Path;
using System.Windows.Threading;

namespace StreamPLAY;

/// <summary>A próxima fatura e quantos dias faltam (a fatura em aberto ou, sem ela, a próxima que o painel vai criar).</summary>
public record Situacao(Conta.Acesso A, DateTime Hoje, DateTime? Venc, double Valor, int Ciclo, int? Dias);

public static class Cliente
{
    static readonly CultureInfo Br = new("pt-BR");

    public static Situacao De(Conta.Resultado r, Conta.Renovacao extra = null)
    {
        var a = r?.Acesso;
        if (a == null) return null;
        var hoje = r.Hoje.Date;
        bool temFatura = a.FaturaVenc != null;
        var venc = temFatura ? a.FaturaVenc : a.ProxVenc ?? extra?.ProxVenc;
        double valor = temFatura ? a.FaturaValor ?? 0 : a.Valor is > 0 ? a.Valor.Value : extra?.Valor ?? 0;
        return new(a, hoje, venc?.Date, valor, a.Ciclo, venc is { } v ? (int)(v.Date - hoje).TotalDays : null);
    }

    /// <summary>Uma linha curta para o menu do perfil: "Próxima fatura 15/01 · faltam 12 dias".</summary>
    public static string ResumoVenc(Conta.Resultado r)
    {
        var s = De(r);
        if (s == null) return "";
        if (s.A.Teste is { Fim: { } fim }) return "Teste grátis até " + Conta.QuandoAcaba(fim);
        if (s.Dias is not { } d || s.Venc is not { } v) return "Conta ativa";
        if (d < 0) return $"Fatura vencida em {Curta(v)}";
        if (d == 0) return "A fatura vence hoje";
        return $"Próxima fatura {Curta(v)} · " + (d == 1 ? "falta 1 dia" : $"faltam {d} dias");
    }

    public static string Data(DateTime d) => d.ToString("dd/MM/yyyy", Br);
    public static string Curta(DateTime d) => d.ToString("dd/MM", Br);
    public static string Longa(DateTime d) => d.ToString("dddd, d 'de' MMMM", Br);
    public static string Numero(int n) => n.ToString("N0", Br);
    public static string Qtd(int n, string um, string varios) => $"{Numero(n)} {(n == 1 ? um : varios)}";
    public static string Meses(int m) => m == 1 ? "1 mês" : $"{m} meses";
    public static string PrimeiroNome(string s) => (s ?? "").Trim().Split((char[])null, StringSplitOptions.RemoveEmptyEntries).FirstOrDefault() ?? "";

    /// <summary>"agora há pouco", "há 12 minutos", "hoje às 14:10", "ontem às 21:00", "há 3 dias".</summary>
    public static string Quando(DateTimeOffset visto)
    {
        var agora = DateTimeOffset.Now;
        var min = Math.Round((agora - visto).TotalMinutes);
        if (min < 60) return min <= 1 ? "agora há pouco" : $"há {min} minutos";
        var l = visto.ToLocalTime();
        int d = (int)(DateTime.Today - l.Date).TotalDays;
        return d <= 0 ? $"hoje às {l:HH:mm}" : d == 1 ? $"ontem às {l:HH:mm}" : $"há {d} dias";
    }
}

/// <summary>
/// Área do cliente (igual à do site, web/js/cliente.js, e à do Android): a próxima fatura e quantos dias faltam, pagar
/// 1, 3 ou 6 meses adiantado pelo Pix, o que o plano tem, os canais liberados, os aparelhos da conta (o dono tira um
/// aparelho daqui) e o avatar. Os valores e as datas de "pagar adiantado" vêm do servidor do Pix (POST /renovar).
/// A tela é remontada inteira a cada mudança (Montar): são poucos elementos e muda pouco.
/// </summary>
public class ClienteView : UserControl
{
    static readonly Dictionary<int, string> Por = new() { [1] = "mês", [3] = "trimestre", [6] = "semestre", [12] = "ano" };
    static readonly Dictionary<int, string> NomeCiclo = new() { [1] = "Mensal", [3] = "Trimestral", [6] = "Semestral", [12] = "Anual" };

    /// <summary>O Pix que está na tela: gerando, pronto (com o QR Code) ou deu erro.</summary>
    record PixNaTela(int Meses, string Estado, Conta.Pix P = null, string Erro = null);

    readonly string _id = Store.D.AcessoId;
    Conta.Resultado _r = MainWindow.I.ContaAtual;
    Conta.Renovacao _renov;
    string _renovErro = "", _renovDe;
    List<Conta.ApConta> _aparelhos;
    string _apPergunta, _apRemovendo, _apErro = "";
    int _escolha;
    PixNaTela _pix;
    string _assin0 = "", _confirmado = "";
    readonly DispatcherTimer _espera = new() { Interval = TimeSpan.FromSeconds(8) };
    DateTime _esperaDesde;
    bool _conferindo, _vivo = true;
    readonly StackPanel _corpo = new();
    readonly ScrollViewer _sv;
    FrameworkElement _verConfirmado;

    public ClienteView()
    {
        Focusable = true;
        var fundo = new Border { Background = P.B(0xCC000000) };
        fundo.MouseLeftButtonDown += (_, _) => MainWindow.I.CloseOverlay();
        var painel = new Border
        {
            Child = _corpo, MaxWidth = 1000, Margin = new Thickness(40, 34, 40, 40), Background = P.Fundo, CornerRadius = new CornerRadius(14),
            BorderBrush = P.B(0x1AFFFFFF), BorderThickness = new Thickness(1), VerticalAlignment = VerticalAlignment.Top,
        };
        painel.MouseLeftButtonDown += (_, e) => e.Handled = true;
        painel.Clip = null;
        var area = new Grid { Background = Brushes.Transparent };
        area.MouseLeftButtonDown += (_, _) => MainWindow.I.CloseOverlay();
        area.Children.Add(painel);
        _sv = new ScrollViewer { Content = area, VerticalScrollBarVisibility = ScrollBarVisibility.Auto };
        Smooth.SetOn(_sv, true);
        var raiz = new Grid();
        raiz.Children.Add(fundo);
        raiz.Children.Add(_sv);
        Content = raiz;

        _espera.Tick += async (_, _) =>
        {
            if (DateTime.Now - _esperaDesde > TimeSpan.FromMinutes(20)) _espera.Interval = TimeSpan.FromMinutes(1);
            if (await ConferirPagamento(manualmente: false)) _espera.Stop();
        };
        Loaded += (_, _) => { _vivo = true; MainWindow.I.AvatarMudou += Montar; Focus(); };
        Unloaded += (_, _) => { _vivo = false; _espera.Stop(); MainWindow.I.AvatarMudou -= Montar; };
        Montar();
        _ = Abrir();
    }

    async Task Abrir()
    {
        if (_id == null) return;
        CarregarRenov();
        _ = CarregarAparelhos();
        // os dados mais novos da conta (a tela abre com os da última conferência)
        var n = await Conta.VerificarAsync(_id);
        if (!_vivo || n.Acesso == null) return;
        _r = n;
        MainWindow.I.ContaRelida(n);
        CarregarRenov();
        Montar();
    }

    async Task CarregarAparelhos()
    {
        try { _aparelhos = await Conta.ListarAparelhosAsync(_id); }
        catch (Exception) { _aparelhos = new(); }
        if (_vivo) Montar();
    }

    void CarregarRenov(bool forcar = false)
    {
        var a = _r?.Acesso;
        if (_id == null || string.IsNullOrWhiteSpace(a?.PixUrl) || a.Teste != null) { _renov = null; _renovDe = null; return; }
        var url = a.PixUrl;
        if (!forcar && _renovDe == url) return;
        _renovDe = url;
        _renov = null;
        _renovErro = "";
        _ = Renovar(url);
    }

    async Task Renovar(string url)
    {
        try { _renov = await Conta.RenovarAsync(url, _id); }
        catch (Exception ex)
        {
            _renovErro = ex is Conta.ErroPix && !string.IsNullOrWhiteSpace(ex.Message) ? ex.Message : "Não foi possível consultar os planos agora.";
            _renovDe = null;
        }
        if (_vivo) Montar();
    }

    static string Assinatura(Conta.Resultado r)
    {
        var a = r?.Acesso;
        return a == null ? "" : string.Join("|", a.Ativo, a.FaturaVenc, a.FaturaValor, a.ProxVenc, a.BloqueiaEm, a.Teste != null);
    }

    async Task<bool> ConferirPagamento(bool manualmente)
    {
        if (_id == null || _conferindo) return false;
        _conferindo = true;
        try
        {
            var n = await Conta.VerificarAsync(_id);
            if (!_vivo) return true;
            if (n.Acesso != null && _assin0.Length > 0 && Assinatura(n) != _assin0)
            {
                var ate = _pix?.P?.Ate;
                _r = n;
                MainWindow.I.ContaRelida(n);
                _pix = null;
                _assin0 = "";
                _espera.Stop();
                _confirmado = ate is { } d ? $"Pagamento confirmado! Você está em dia até {Cliente.Data(d)}." : "Pagamento confirmado! Obrigado.";
                MainWindow.I.Toast("Pagamento confirmado!");
                CarregarRenov(forcar: true);
                Montar();
                return true;
            }
            if (manualmente) MainWindow.I.Toast("Ainda não caiu. Se já pagou, espere um minutinho.");
            return false;
        }
        finally { _conferindo = false; }
    }

    async void GerarPix(int qm)
    {
        var a = _r?.Acesso;
        if (a?.PixUrl is not { } url || _id == null) return;
        _pix = new(qm, "gerando");
        _espera.Stop();
        Montar();
        try
        {
            // a conta "de antes" é lida junto: o pagamento só pode cair depois que o Pix existe
            var pp = Conta.PixAsync(url, _id, qm);
            var nn = Conta.VerificarAsync(_id);
            var p = await pp;
            var n = await nn;
            if (!_vivo || _pix?.Meses != qm) return;
            if (n.Acesso != null) _r = n;
            _assin0 = Assinatura(_r);
            _pix = new(qm, "pronto", p);
            if (p.Pendente)
            {
                _esperaDesde = DateTime.Now;
                _espera.Interval = TimeSpan.FromSeconds(8);
                _espera.Start();
            }
        }
        catch (Exception ex)
        {
            if (!_vivo || _pix?.Meses != qm) return;
            _pix = new(qm, "erro", Erro: ex is Conta.ErroPix && !string.IsNullOrWhiteSpace(ex.Message) ? ex.Message : "Não foi possível gerar o Pix agora.");
        }
        Montar();
    }

    async void RemoverAparelho(Conta.ApConta x)
    {
        if (_id == null || _apRemovendo != null) return;
        _apRemovendo = x.Id;
        _apErro = "";
        Montar();
        try
        {
            await Conta.RemoverAparelhoAsync(_id, x.Id);
            _aparelhos = (_aparelhos ?? new()).Where(a => a.Id != x.Id).ToList();
            _apPergunta = null;
            MainWindow.I.Toast($"{x.Nome} foi removido da conta.");
        }
        catch (Exception ex) { _apErro = ex is InvalidOperationException ? ex.Message : "Não consegui remover agora. Tente de novo."; }
        _apRemovendo = null;
        if (_vivo) Montar();
    }

    // ---------- a tela ----------

    void Montar()
    {
        var s = Cliente.De(_r, _renov);
        var a = s?.A;
        var contato = string.IsNullOrWhiteSpace(a?.Negocio) ? "o suporte" : a.Negocio;
        _corpo.Children.Clear();
        _verConfirmado = null;
        _corpo.Children.Add(Topo(s));

        var colunas = new Grid { Margin = new Thickness(24, 0, 24, 0) };
        colunas.ColumnDefinitions.Add(new ColumnDefinition());
        colunas.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(14) });
        colunas.ColumnDefinitions.Add(new ColumnDefinition());
        var esq = new StackPanel();
        var dir = new StackPanel();
        Grid.SetColumn(dir, 2);
        colunas.Children.Add(esq);
        colunas.Children.Add(dir);
        esq.Children.Add(CartaoVenc(s, contato));
        esq.Children.Add(CartaoRenovar(s, contato));
        esq.Children.Add(CartaoMais(contato));
        dir.Children.Add(CartaoPlano(s));
        dir.Children.Add(CartaoAparelhos(a, contato));
        _corpo.Children.Add(colunas);
        var canais = CartaoCanais();
        canais.Margin = new Thickness(24, 0, 24, 24);
        _corpo.Children.Add(canais);

        // o aviso verde do pagamento aparece na tela sozinho
        if (_verConfirmado is { } ver)
            Dispatcher.BeginInvoke(DispatcherPriority.Loaded, () => { try { ver.BringIntoView(); } catch (InvalidOperationException) { } });
    }

    FrameworkElement Topo(Situacao s)
    {
        var a = s?.A;
        var cor = Avatares.CorPrincipal(Store.D.Avatar);
        var grad = new LinearGradientBrush(Color.FromArgb(82, cor.R, cor.G, cor.B), Color.FromArgb(0, cor.R, cor.G, cor.B), 90);
        var g = new Grid { Background = grad, Margin = new Thickness(0, 0, 0, 4) };
        g.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        g.ColumnDefinitions.Add(new ColumnDefinition());
        g.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

        // o avatar (clicar troca) com o lápis no canto
        const double lado = 84;
        var av = new Grid { Width = lado, Height = lado, Margin = new Thickness(24, 22, 18, 16), VerticalAlignment = VerticalAlignment.Center, ToolTip = "Trocar avatar" };
        av.Children.Add(Avatares.Imagem(Store.D.Avatar, Store.D.Login, lado, lado * 0.26));
        av.Children.Add(new Border
        {
            Width = 26, Height = 26, CornerRadius = new CornerRadius(13), Background = Brushes.White, HorizontalAlignment = HorizontalAlignment.Right,
            VerticalAlignment = VerticalAlignment.Bottom, Margin = new Thickness(0, 0, -2, -2), Child = P.Icone("S.Editar", 15, Brushes.Black),
        });
        System.Windows.Automation.AutomationProperties.SetName(av, "Trocar avatar");
        g.Children.Add(P.Clicavel(av, () => MainWindow.I.AbrirAvatares()));

        var textos = new StackPanel { VerticalAlignment = VerticalAlignment.Center, Margin = new Thickness(0, 16, 0, 10) };
        textos.Children.Add(P.Texto("Área do cliente", 13, P.Sub, FontWeights.SemiBold, quebra: false));
        var nome = Cliente.PrimeiroNome(a?.Nome);
        textos.Children.Add(P.Texto(nome.Length > 0 ? $"Olá, {nome}!" : "Olá!", 28, Brushes.White, FontWeights.Bold, quebra: false));
        var info = new WrapPanel { Margin = new Thickness(0, 4, 0, 0) };
        info.Children.Add(P.Margem(P.Linha(P.Margem(P.Icone("S.Conta", 16, P.Sub), 0, 0, 5, 0),
            P.Texto(Store.D.Login ?? a?.Login ?? "—", 14, P.Sub, quebra: false)), 0, 2, 12, 2));
        info.Children.Add(Selo(s));
        textos.Children.Add(info);
        Grid.SetColumn(textos, 1);
        g.Children.Add(textos);

        var x = P.Fechar(() => MainWindow.I.CloseOverlay());
        x.VerticalAlignment = VerticalAlignment.Top;
        x.Margin = new Thickness(8, 20, 22, 0);
        Grid.SetColumn(x, 2);
        g.Children.Add(x);
        return g;
    }

    static FrameworkElement Selo(Situacao s)
    {
        string ic, texto;
        SolidColorBrush tom;
        if (s == null) (ic, texto, tom) = (null, "Sem conexão", P.Dim);
        else if (s.A.Teste != null) (ic, texto, tom) = ("S.Relogio", "Teste grátis", P.Azul);
        else if (s.Dias == null) (ic, texto, tom) = ("S.Escudo", "Conta ativa", P.Verde);
        else if (s.Dias < 0) (ic, texto, tom) = ("S.Ajuda", "Fatura vencida", P.VermelhoClaro);
        else if (s.Dias <= 3) (ic, texto, tom) = ("S.Relogio", s.Dias == 0 ? "Vence hoje" : "Vence em breve", P.Amarelo);
        else (ic, texto, tom) = ("S.Escudo", "Em dia", P.Verde);
        return P.Pilula(texto, tom, P.Alfa(tom, 0.16), ic, 13);
    }

    // ---------- cartões ----------

    static Border Cartao(string titulo, string icone, string extra, params UIElement[] conteudo)
    {
        var pilha = new StackPanel();
        var topo = new DockPanel { Margin = new Thickness(0, 0, 0, 12) };
        topo.Children.Add(P.Margem(P.Icone(icone, 20, P.VermelhoClaro), 0, 0, 9, 0));
        var t = P.Texto(titulo, 17, Brushes.White, FontWeights.Bold, quebra: false);
        t.VerticalAlignment = VerticalAlignment.Center;
        if (extra != null)
        {
            var pl = P.Pilula(extra, Brushes.White, P.B(0x26FFFFFF));
            pl.Margin = new Thickness(8, 0, 0, 0);
            pl.HorizontalAlignment = HorizontalAlignment.Left;
            topo.Children.Add(P.Linha(t, pl));
        }
        else topo.Children.Add(t);
        pilha.Children.Add(topo);
        foreach (var c in conteudo) if (c != null) pilha.Children.Add(c);
        return new Border
        {
            Child = pilha, Background = P.Cartao, CornerRadius = new CornerRadius(12), BorderBrush = P.B(0x1AFFFFFF),
            BorderThickness = new Thickness(1), Padding = new Thickness(18, 16, 18, 18), Margin = new Thickness(0, 0, 0, 14),
        };
    }

    static TextBlock Dim(string t, double cima = 0) => P.Texto(t, 14, P.Sub, cima: cima);

    static Border Alerta(string texto, SolidColorBrush tom)
    {
        var t = P.Texto(texto, 13, Brushes.White);
        t.VerticalAlignment = VerticalAlignment.Center;
        var d = new DockPanel();
        d.Children.Add(P.Margem(P.Icone(tom == P.Verde ? "S.Escudo" : "S.Ajuda", 18, tom), 0, 0, 8, 0));
        d.Children.Add(t);
        return new Border { Child = d, Background = P.Alfa(tom, 0.12), CornerRadius = new CornerRadius(8), Padding = new Thickness(10), Margin = new Thickness(0, 12, 0, 0) };
    }

    /// <summary>O anel dos dias que faltam (cheio = o ciclo inteiro pela frente).</summary>
    static FrameworkElement Anel(double frac, string grande, string pequeno, SolidColorBrush cor)
    {
        const double L = 108, W = 9;
        var g = new Grid { Width = L, Height = L, Margin = new Thickness(0, 0, 18, 0), VerticalAlignment = VerticalAlignment.Center };
        g.Children.Add(new Ellipse { Stroke = P.B(0x24FFFFFF), StrokeThickness = W });
        frac = Math.Clamp(frac, 0, 1);
        if (frac >= 0.999) g.Children.Add(new Ellipse { Stroke = cor, StrokeThickness = W });
        else if (frac > 0)
        {
            double r = (L - W) / 2, c = L / 2, ang = frac * 360, rad = (ang - 90) * Math.PI / 180;
            var fig = new PathFigure { StartPoint = new Point(c, c - r) };
            fig.Segments.Add(new ArcSegment(new Point(c + r * Math.Cos(rad), c + r * Math.Sin(rad)), new Size(r, r), 0, ang > 180, SweepDirection.Clockwise, true));
            g.Children.Add(new Path
            {
                Data = new PathGeometry(new[] { fig }), Stroke = cor, StrokeThickness = W,
                StrokeStartLineCap = PenLineCap.Round, StrokeEndLineCap = PenLineCap.Round,
            });
        }
        var txt = new StackPanel { HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center };
        var gr = P.Texto(grande, grande.Length > 3 ? 22 : 28, Brushes.White, FontWeights.Black, quebra: false);
        gr.HorizontalAlignment = HorizontalAlignment.Center;
        var pq = P.Texto(pequeno, 11, P.Sub);
        pq.TextAlignment = TextAlignment.Center;
        pq.MaxWidth = 78;
        pq.LineHeight = 13;
        pq.HorizontalAlignment = HorizontalAlignment.Center;
        txt.Children.Add(gr);
        txt.Children.Add(pq);
        g.Children.Add(txt);
        return g;
    }

    static FrameworkElement LadoALado(FrameworkElement esquerda, FrameworkElement direita)
    {
        var d = new DockPanel();
        d.Children.Add(esquerda);
        direita.VerticalAlignment = VerticalAlignment.Center;
        d.Children.Add(direita);
        return d;
    }

    UIElement CartaoVenc(Situacao s, string contato)
    {
        if (s == null) return Cartao("Próxima fatura", "S.Calendario", null, Dim("Não consegui ver os dados da sua conta agora. Verifique a internet."));
        var a = s.A;
        if (a.Teste is { } t)
        {
            var resta = t.Fim is { } fim ? Math.Max(0, (fim - DateTimeOffset.Now).TotalMilliseconds) : 0;
            var total = Math.Max(1, t.Horas * 3_600_000);
            int h = (int)(resta / 3_600_000);
            var col = new StackPanel();
            col.Children.Add(P.Texto(t.Fim is { } f2 ? "Até " + Conta.QuandoAcaba(f2) : "Começando...", 19, Brushes.White, FontWeights.Bold));
            if ((a.FaturaValor ?? 0) > 0) col.Children.Add(P.Texto(Conta.Dinheiro(a.FaturaValor), 16, Brushes.White, cima: 4));
            col.Children.Add(P.Texto("Assine para continuar assistindo depois do teste.", 14, P.Azul, cima: 6));
            return Cartao("Seu teste grátis", "S.Relogio", null, LadoALado(
                Anel(resta / total, h >= 1 ? $"{h}" : $"{(int)Math.Ceiling(resta / 60000)}", h >= 1 ? (h == 1 ? "hora" : "horas") : "minutos", P.Azul), col));
        }
        if (s.Venc is not { } venc) return Cartao("Próxima fatura", "S.Calendario", null, Dim($"Não há nenhuma fatura programada. Qualquer dúvida, fale com {contato}."));
        int dias = s.Dias ?? 0;
        bool atraso = dias < 0;
        var tom = atraso ? P.VermelhoClaro : dias <= 3 ? P.Amarelo : P.Verde;
        double frac = atraso ? 1 : Math.Clamp(dias / (s.Ciclo * 30.0), 0.02, 1);
        int n = Math.Abs(dias);
        var rotulo = dias == 0 ? "vence hoje" : atraso ? (n == 1 ? "dia de atraso" : "dias de atraso") : (n == 1 ? "dia" : "dias");
        var frase = atraso ? $"Venceu em {Cliente.Data(venc)}. Pague para não perder o acesso."
            : dias == 0 ? "Vence hoje." : dias == 1 ? "Vence amanhã." : $"Faltam {dias} dias para vencer.";
        bool liberado = a.LiberadoAte is { } lib && lib >= s.Hoje;
        var c = new StackPanel();
        c.Children.Add(P.Texto(Cliente.Data(venc), 21, Brushes.White, FontWeights.Bold, quebra: false));
        c.Children.Add(P.Texto(Cliente.Longa(venc), 14, P.Sub, quebra: false));
        if (s.Valor > 0) c.Children.Add(P.Texto(Conta.Dinheiro(s.Valor), 16, Brushes.White, FontWeights.SemiBold, cima: 6));
        c.Children.Add(P.Texto(frase, 14, tom, cima: 4));
        return Cartao("Próxima fatura", "S.Calendario", null,
            LadoALado(Anel(frac, dias == 0 ? "Hoje" : $"{n}", rotulo, tom), c),
            atraso && a.BloqueiaEm is { } b && !liberado ? Alerta($"Se não for paga, o acesso é bloqueado em {Cliente.Data(b)}.", P.VermelhoClaro) : null,
            liberado ? Alerta($"Seu acesso foi liberado até {Cliente.Data(a.LiberadoAte.Value)}.", P.Verde) : null);
    }

    UIElement CartaoPlano(Situacao s)
    {
        var a = s?.A;
        var lib = MainWindow.I.Lib;
        int ciclo = s?.Ciclo ?? 1;
        double valor = a?.Valor is > 0 ? a.Valor.Value : _renov?.Valor ?? 0;
        var topo = new WrapPanel();
        topo.Children.Add(P.Texto(!string.IsNullOrWhiteSpace(a?.Plano) ? a.Plano : NomeCiclo.GetValueOrDefault(ciclo, "Mensal"), 22, Brushes.White, FontWeights.Bold, quebra: false));
        if (valor > 0)
        {
            var v = P.Texto((a?.Teste != null ? "depois do teste, " : "") + $"{Conta.Dinheiro(valor)} por {Por.GetValueOrDefault(ciclo, "mês")}", 14, P.Sub, quebra: false);
            v.VerticalAlignment = VerticalAlignment.Bottom;
            v.Margin = new Thickness(10, 0, 0, 4);
            topo.Children.Add(v);
        }
        var itens = new List<(string, string)>();
        int f = lib?.AllMovies.Count ?? 0, se = lib?.AllSeries.Count ?? 0, ca = lib?.AllChannels.Count ?? 0;
        if (f > 0) itens.Add(("G.Film", Cliente.Qtd(f, "filme", "filmes")));
        if (se > 0) itens.Add(("G.Tv", Cliente.Qtd(se, "série", "séries")));
        if (ca > 0) itens.Add(("G.Live", Cliente.Qtd(ca, "canal ao vivo", "canais ao vivo")));
        if (a != null) itens.Add(("S.Pc", a.Limite > 0 ? $"Até {Cliente.Qtd(a.Limite, "aparelho", "aparelhos")} ao mesmo tempo" : "Aparelhos sem limite"));
        itens.Add(("S.Celular", "No site, no PC, no celular e na TV"));
        itens.Add(("G.Bookmark", "Minha lista e \"Continuar assistindo\" em todos os aparelhos"));
        var lista = new StackPanel { Margin = new Thickness(0, 4, 0, 0) };
        foreach (var (ic, t) in itens)
        {
            var caixa = new Border { Width = 28, Height = 28, CornerRadius = new CornerRadius(7), Background = P.B(0x1AFFFFFF), Child = P.Icone(ic, 16, Brushes.White), Margin = new Thickness(0, 0, 10, 0) };
            var tx = P.Texto(t, 14, P.B(0xFFDADAE2));
            tx.VerticalAlignment = VerticalAlignment.Center;
            var d = new DockPanel { Margin = new Thickness(0, 7, 0, 0) };
            d.Children.Add(caixa);
            d.Children.Add(tx);
            lista.Children.Add(d);
        }
        return Cartao("Seu plano", "S.Estrela", null, topo, lista);
    }

    // pagar: o QR Code e o "copia e cola" do Pix gerado
    UIElement AreaPix(int qm)
    {
        var px = _pix;
        if (px == null || px.Meses != qm || px.Estado == "gerando") return null;
        if (px.Estado == "erro") return P.Texto(px.Erro ?? "", 14, P.VermelhoClaro, cima: 10);
        var p = px.P;
        if (!p.Pendente || p.Copia == null) return Dim("Não há nada em aberto para pagar agora.", 10);
        var col = new StackPanel();
        if (Qr(p.Qr) is { } img)
            col.Children.Add(new Border
            {
                Width = 210, Height = 210, Background = Brushes.White, CornerRadius = new CornerRadius(8), Padding = new Thickness(10),
                HorizontalAlignment = HorizontalAlignment.Center, Margin = new Thickness(0, 0, 0, 12),
                Child = new Image { Source = img, Stretch = Stretch.Uniform, SnapsToDevicePixels = true },
            });
        if (col.Children.Count > 0) RenderOptions.SetBitmapScalingMode((UIElement)((Border)col.Children[0]).Child, BitmapScalingMode.NearestNeighbor);
        col.Children.Add(P.Texto($"Pix de {Conta.Dinheiro(p.Valor)}", 19, Brushes.White, FontWeights.Bold));
        if (p.Ate is { } ate) col.Children.Add(P.Texto($"{Cliente.Meses(p.Meses)}: você fica em dia até {Cliente.Data(ate)}.", 14, P.Sub, cima: 2));
        col.Children.Add(Dim("Aponte a câmera do app do banco para o QR Code ou use o Pix copia e cola:", 8));
        var copia = new TextBox
        {
            Text = p.Copia, IsReadOnly = true, Background = Brushes.Transparent, BorderThickness = new Thickness(0), Foreground = P.Dim,
            FontFamily = new FontFamily("Consolas"), FontSize = 12, TextWrapping = TextWrapping.Wrap, MaxHeight = 36, Margin = new Thickness(0, 8, 0, 0),
            CaretBrush = Brushes.White, VerticalScrollBarVisibility = ScrollBarVisibility.Disabled,
        };
        col.Children.Add(copia);
        col.Children.Add(P.Margem(P.Botao("Copiar código Pix", null, primario: true, clique: () =>
        {
            try { Clipboard.SetText(p.Copia); MainWindow.I.Toast("Código Pix copiado. Cole no app do seu banco (Pix copia e cola)."); }
            catch (Exception) { MainWindow.I.Toast("Não consegui copiar agora. Selecione o código e copie com Ctrl+C."); }
        }), 0, 8, 0, 0));
        ((FrameworkElement)col.Children[^1]).HorizontalAlignment = HorizontalAlignment.Left;
        var esperando = P.Texto("Esperando o pagamento. Quando cair, esta tela atualiza sozinha.", 13, P.Verde);
        esperando.VerticalAlignment = VerticalAlignment.Center;
        var linha = new DockPanel { Margin = new Thickness(0, 12, 0, 0) };
        linha.Children.Add(P.Margem(P.Pulso(), 0, 0, 10, 0));
        linha.Children.Add(esperando);
        col.Children.Add(linha);
        if (p.Expira is { } exp) col.Children.Add(P.Texto($"Este Pix vale até {Conta.QuandoAcaba(exp)}.", 12, P.Dim, cima: 6));
        var jaPaguei = P.Botao("Já paguei", "S.Atualizar", clique: () => _ = ConferirPagamento(manualmente: true));
        jaPaguei.HorizontalAlignment = HorizontalAlignment.Left;
        jaPaguei.Margin = new Thickness(0, 10, 0, 0);
        col.Children.Add(jaPaguei);
        var caixa = P.Caixa(col, P.Escuro, 10, P.Borda);
        caixa.Margin = new Thickness(0, 14, 0, 0);
        return caixa;
    }

    static readonly Dictionary<string, BitmapImage> Qrs = new();
    static BitmapImage Qr(string b64)
    {
        if (string.IsNullOrEmpty(b64)) return null;
        if (Qrs.TryGetValue(b64, out var q)) return q;
        try
        {
            var img = new BitmapImage();
            img.BeginInit();
            img.CacheOption = BitmapCacheOption.OnLoad;
            img.StreamSource = new MemoryStream(Convert.FromBase64String(b64));
            img.EndInit();
            img.Freeze();
            Qrs.Clear();
            return Qrs[b64] = img;
        }
        catch (Exception) { return null; }
    }

    UIElement BotaoPagar(int qm, double valor, string texto)
    {
        var px = _pix;
        if (px?.Meses == qm && px.Estado == "pronto" && px.P?.Pendente == true) return null;
        bool gerando = px?.Meses == qm && px.Estado == "gerando";
        var b = P.Botao(gerando ? "Gerando o Pix..." : texto ?? $"Pagar {Conta.Dinheiro(valor)} com Pix", "S.Cartao", primario: true, clique: () => GerarPix(qm), tam: 16);
        b.IsEnabled = !gerando;
        b.HorizontalAlignment = HorizontalAlignment.Stretch;
        b.Margin = new Thickness(0, 14, 0, 0);
        return b;
    }

    UIElement Manual(Conta.Opcao op, string contato)
    {
        var chave = _r?.Acesso?.Pix;
        if (string.IsNullOrWhiteSpace(chave)) return Dim($"Para pagar, fale com {contato}.", 10);
        var col = new StackPanel();
        col.Children.Add(Dim($"Pague {(op != null ? Conta.Dinheiro(op.Valor) + " " : "")}pela chave Pix abaixo e mande o comprovante para {contato}:"));
        col.Children.Add(new TextBox
        {
            Text = chave, IsReadOnly = true, Background = Brushes.Transparent, BorderThickness = new Thickness(0), Foreground = Brushes.White,
            FontSize = 17, FontWeight = FontWeights.SemiBold, Margin = new Thickness(0, 8, 0, 0), CaretBrush = Brushes.White,
        });
        var cp = P.Botao("Copiar chave Pix", clique: () =>
        {
            try { Clipboard.SetText(chave); MainWindow.I.Toast("Chave Pix copiada"); } catch (Exception) { }
        });
        cp.HorizontalAlignment = HorizontalAlignment.Left;
        cp.Margin = new Thickness(0, 10, 0, 0);
        col.Children.Add(cp);
        var caixa = P.Caixa(col, P.Escuro, 10, P.Borda);
        caixa.Margin = new Thickness(0, 12, 0, 0);
        return caixa;
    }

    UIElement Confirmado()
    {
        if (_confirmado.Length == 0) return null;
        var t = P.Texto(_confirmado, 14, Brushes.White, FontWeights.SemiBold);
        t.VerticalAlignment = VerticalAlignment.Center;
        var d = new DockPanel();
        d.Children.Add(P.Margem(P.Icone("G.Check", 20, P.Verde, 2.6), 0, 0, 8, 0));
        d.Children.Add(t);
        var b = new Border { Child = d, Background = P.Alfa(P.Verde, 0.15), CornerRadius = new CornerRadius(8), Padding = new Thickness(10), Margin = new Thickness(0, 0, 0, 12) };
        _verConfirmado = b;
        return b;
    }

    UIElement CartaoRenovar(Situacao s, string contato)
    {
        var a = s?.A;
        if (a == null) return Cartao("Renovar", "S.Cartao", null, Dim("Sem conexão agora."));
        if (a.Teste != null)
            return Cartao("Assinar o StreamPLAY", "S.Cartao", null,
                Confirmado(),
                Dim($"Gostou? Assine agora e continue assistindo sem parar{((a.FaturaValor ?? 0) > 0 ? ", por " + Conta.Dinheiro(a.FaturaValor) : "")}."),
                !string.IsNullOrWhiteSpace(a.PixUrl) ? BotaoPagar(0, a.FaturaValor ?? 0, "Assinar agora com Pix") : Manual(null, contato),
                AreaPix(0));

        var partes = new List<UIElement>
        {
            Confirmado(),
            Dim(s.Dias is < 0
                ? "Escolha por quanto tempo quer ficar em dia. Como a fatura já venceu, o tempo conta a partir do dia em que você pagar."
                : "Escolha por quanto tempo quer ficar em dia. O tempo é somado ao que você já tem."),
        };
        List<Conta.Opcao> ops;
        if (string.IsNullOrWhiteSpace(a.PixUrl))
        {
            double v = a.Valor ?? 0;
            ops = v > 0 ? new[] { 1, 3, 6 }.Where(m => m % s.Ciclo == 0).Select(m => new Conta.Opcao(m, Math.Round(v * m / s.Ciclo, 2), m / s.Ciclo, null)).ToList() : new();
        }
        else ops = _renov?.Opcoes;

        if (ops == null && _renovErro.Length > 0)
        {
            partes.Add(P.Texto(_renovErro, 14, P.VermelhoClaro, cima: 10));
            var b = P.Botao("Tentar de novo", "S.Atualizar", clique: () => { CarregarRenov(forcar: true); Montar(); });
            b.HorizontalAlignment = HorizontalAlignment.Left;
            b.Margin = new Thickness(0, 10, 0, 0);
            partes.Add(b);
        }
        else if (ops == null)
        {
            // carregando: três caixas cinzas no lugar das opções
            var g = new UniformGrid { Rows = 1, Columns = 3, Margin = new Thickness(-5, 12, -5, 0) };
            for (int i = 0; i < 3; i++) g.Children.Add(new Border { Height = 96, CornerRadius = new CornerRadius(10), Background = P.B(0x14FFFFFF), Margin = new Thickness(5, 0, 5, 0) });
            partes.Add(g);
        }
        else if (ops.Count == 0)
        {
            partes.Add(Dim($"Para renovar a sua conta, fale com {contato}.", 10));
            partes.Add(Manual(null, contato));
        }
        else
        {
            if (!ops.Any(o => o.Meses == _escolha)) _escolha = ops[0].Meses;
            var op = ops.First(o => o.Meses == _escolha);
            var g = new UniformGrid { Rows = 1, Columns = ops.Count, Margin = new Thickness(-5, 12, -5, 0) };
            foreach (var o in ops) g.Children.Add(OpcaoRenovar(o, s.Ciclo, o.Meses == _escolha));
            partes.Add(g);
            partes.Add(!string.IsNullOrWhiteSpace(a.PixUrl) ? BotaoPagar(op.Meses, op.Valor, null) : Manual(op, contato));
            partes.Add(AreaPix(op.Meses));
        }
        return Cartao("Renovar e pagar adiantado", "S.Cartao", null, partes.ToArray());
    }

    FrameworkElement OpcaoRenovar(Conta.Opcao o, int ciclo, bool ativa)
    {
        bool normal = o.Faturas * ciclo == o.Meses;
        var col = new StackPanel { HorizontalAlignment = HorizontalAlignment.Center };
        UIElement Centro(TextBlock t) { t.HorizontalAlignment = HorizontalAlignment.Center; t.TextAlignment = TextAlignment.Center; return t; }
        col.Children.Add(Centro(P.Texto(Cliente.Meses(o.Meses), 13, P.Sub, FontWeights.SemiBold, quebra: false)));
        col.Children.Add(Centro(P.Texto(Conta.Dinheiro(o.Valor), 18, Brushes.White, FontWeights.Bold, quebra: false, cima: 2)));
        col.Children.Add(Centro(P.Texto(!normal ? "Inclui a fatura vencida" : o.Meses > 1 ? $"{Conta.Dinheiro(o.Valor / o.Meses)} por mês" : "Mais 1 mês de acesso", 11.5, P.Sub, cima: 2)));
        if (o.Ate is { } ate) col.Children.Add(Centro(P.Texto($"Em dia até {Cliente.Data(ate)}", 11.5, P.Verde, cima: 4)));
        var g = new Grid();
        g.Children.Add(col);
        if (ativa)
            g.Children.Add(new Border
            {
                Width = 18, Height = 18, CornerRadius = new CornerRadius(9), Background = P.Vermelho, HorizontalAlignment = HorizontalAlignment.Right,
                VerticalAlignment = VerticalAlignment.Top, Margin = new Thickness(0, -6, -4, 0), Child = P.Icone("G.Check", 12, Brushes.White, 3),
            });
        var normalBorda = ativa ? P.VermelhoClaro : P.B(0x33FFFFFF);
        var b = new Border
        {
            Child = g, Background = ativa ? P.Alfa(P.Vermelho, 0.16) : P.B(0x0FFFFFFF), CornerRadius = new CornerRadius(10),
            BorderBrush = normalBorda, BorderThickness = new Thickness(1.5), Padding = new Thickness(10, 12, 10, 12), Margin = new Thickness(5, 0, 5, 0),
        };
        b.MouseEnter += (_, _) => { b.BorderBrush = Brushes.White; };
        b.MouseLeave += (_, _) => { b.BorderBrush = normalBorda; };
        System.Windows.Automation.AutomationProperties.SetName(b, Cliente.Meses(o.Meses));
        return P.Clicavel(b, () => { if (_escolha != o.Meses) { _escolha = o.Meses; Montar(); } });
    }

    FrameworkElement CartaoCanais()
    {
        var lib = MainWindow.I.Lib;
        var canais = lib?.AllChannels ?? new List<Item>();
        if (canais.Count == 0) return Cartao("Canais liberados", "G.Live", null, Dim("A sua lista não tem canais ao vivo."));
        var partes = new List<UIElement>();
        var logos = canais.Where(c => !string.IsNullOrWhiteSpace(c.Logo)).Take(12).ToList();
        if (logos.Count >= 4)
        {
            var linha = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(0, 0, 0, 12), ClipToBounds = true };
            foreach (var c in logos)
            {
                var img = new Image { Stretch = Stretch.Uniform, ToolTip = c.Name };
                Img.SetDecode(img, 120);
                Img.SetSrc(img, c.Logo);
                linha.Children.Add(new Border
                {
                    Width = 64, Height = 44, CornerRadius = new CornerRadius(8), Background = P.B(0x14FFFFFF), Padding = new Thickness(6),
                    Margin = new Thickness(0, 0, 8, 0), Child = img,
                });
            }
            partes.Add(linha);
        }
        partes.Add(Dim("Clique numa categoria para ver os canais dela:"));
        var chips = new WrapPanel { Margin = new Thickness(0, 10, 0, 0) };
        foreach (var cat in lib.Channels.Where(c => c.Items.Count > 0)) chips.Children.Add(Categoria(cat.Name, cat.Items.Count));
        partes.Add(chips);
        return Cartao("Canais liberados", "G.Live", Cliente.Numero(canais.Count), partes.ToArray());
    }

    static FrameworkElement Categoria(string nome, int n)
    {
        var t = new TextBlock { Text = nome, Foreground = Brushes.White, FontSize = 14, MaxWidth = 240, TextTrimming = TextTrimming.CharacterEllipsis, VerticalAlignment = VerticalAlignment.Center };
        var q = new TextBlock { Text = Cliente.Numero(n), Foreground = P.Dim, FontSize = 13, FontWeight = FontWeights.Bold, Margin = new Thickness(7, 0, 0, 0), VerticalAlignment = VerticalAlignment.Center };
        var b = new Border
        {
            Child = P.Linha(t, q), Background = P.B(0x14FFFFFF), BorderBrush = P.B(0x26FFFFFF), BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(99), Padding = new Thickness(13, 6, 13, 7), Margin = new Thickness(0, 0, 8, 8),
        };
        b.MouseEnter += (_, _) => { b.Background = Brushes.White; t.Foreground = Brushes.Black; q.Foreground = P.B(0xFF555555); };
        b.MouseLeave += (_, _) => { b.Background = P.B(0x14FFFFFF); t.Foreground = Brushes.White; q.Foreground = P.Dim; };
        System.Windows.Automation.AutomationProperties.SetName(b, nome);
        return P.Clicavel(b, () => MainWindow.I.IrCanais(nome));
    }

    // O dono da conta tira um aparelho daqui (o mesmo que remover no painel): ele sai da conta e, se o plano estiver no
    // limite, só volta quando sobrar vaga. Este PC não tem o botão (para sair daqui é "Sair da conta").
    // Conta de teste grátis não remove (as regras não deixam: o teste usa os registros para achar aparelho repetido).
    UIElement CartaoAparelhos(Conta.Acesso a, string contato)
    {
        int lim = a?.Limite ?? 0;
        bool podeRemover = a != null && a.Teste == null;
        var lista = _aparelhos;
        var partes = new List<UIElement>();
        if (lista == null) partes.Add(Dim("Carregando..."));
        else if (lista.Count == 0) partes.Add(Dim("Nenhum aparelho registrado ainda."));
        else foreach (var x in lista) partes.Add(LinhaAparelho(x, podeRemover));
        if (lim > 0 && lista != null && lista.Count >= lim)
            partes.Add(Dim(podeRemover ? "Você chegou no limite do plano. Para assistir em outro aparelho, remova um que não usa mais."
                : $"Você chegou no limite do plano. Para trocar de aparelho, fale com {contato}.", 10));
        return Cartao("Seus aparelhos", "S.Pc", lista == null ? null : lim > 0 ? $"{lista.Count} de {lim}" : $"{lista.Count}", partes.ToArray());
    }

    UIElement LinhaAparelho(Conta.ApConta x, bool podeRemover)
    {
        bool perguntando = _apPergunta == x.Id, removendo = _apRemovendo == x.Id, ocupado = _apRemovendo != null;
        var linha = new DockPanel();
        var icone = new Border
        {
            Width = 34, Height = 34, CornerRadius = new CornerRadius(8), Background = P.B(0x1AFFFFFF), Margin = new Thickness(0, 0, 10, 0),
            Child = P.Icone(x.Tipo == "tv" ? "G.Tv" : x.Tipo == "celular" ? "S.Celular" : "S.Pc", 19, Brushes.White),
        };
        linha.Children.Add(icone);
        if (podeRemover && !x.Eu && !perguntando)
        {
            var rm = P.Botao("Remover", "S.Lixeira", clique: () => { if (_apRemovendo == null) { _apPergunta = x.Id; _apErro = ""; Montar(); } }, tam: 14);
            rm.IsEnabled = !ocupado;
            rm.VerticalAlignment = VerticalAlignment.Center;
            rm.Margin = new Thickness(8, 0, 0, 0);
            DockPanel.SetDock(rm, Dock.Right);
            linha.Children.Add(rm);
        }
        if (x.Eu || x.Online)
        {
            var on = P.Pilula("online", P.Verde, P.Alfa(P.Verde, 0.14), tam: 11);
            on.Margin = new Thickness(6, 0, 0, 0);
            DockPanel.SetDock(on, Dock.Right);
            linha.Children.Add(on);
        }
        var textos = new StackPanel { VerticalAlignment = VerticalAlignment.Center };
        textos.Children.Add(P.Texto(x.Nome, 14, Brushes.White, FontWeights.SemiBold, quebra: false));
        textos.Children.Add(P.Texto(x.Eu ? "Este aparelho" : x.Online ? "Conectado agora" : "Usado " + Cliente.Quando(x.Visto), 12, P.Dim, quebra: false));
        linha.Children.Add(textos);

        var col = new StackPanel();
        col.Children.Add(linha);
        if (perguntando)
        {
            col.Children.Add(P.Texto($"Remover {x.Nome}? A vaga dele no seu plano fica livre para outro aparelho."
                + (x.Online ? " Ele está conectado agora: se continuar com a conta aberta, volta a ocupar uma vaga quando tiver uma livre." : ""), 13, Brushes.White, cima: 10));
            var sim = P.Botao(removendo ? "Removendo..." : "Remover", "S.Lixeira", clique: () => RemoverAparelho(x), tam: 14);
            sim.Background = P.Perigo;
            sim.IsEnabled = !removendo;
            var nao = P.Botao("Cancelar", clique: () => { if (_apRemovendo == null) { _apPergunta = null; _apErro = ""; Montar(); } }, tam: 14);
            nao.Margin = new Thickness(10, 0, 0, 0);
            col.Children.Add(P.Margem(P.Linha(sim, nao), 0, 10, 0, 0));
            if (_apErro.Length > 0) col.Children.Add(P.Texto(_apErro, 13, P.VermelhoClaro, cima: 8));
        }
        return new Border
        {
            Child = col, CornerRadius = new CornerRadius(10), Padding = new Thickness(10), Margin = new Thickness(0, 0, 0, 8),
            Background = perguntando ? P.Alfa(P.Perigo, 0.10) : x.Eu ? P.B(0x0FFFFFFF) : Brushes.Transparent,
            BorderBrush = perguntando ? P.Alfa(P.Perigo, 0.5) : P.B(0x1AFFFFFF), BorderThickness = new Thickness(1),
        };
    }

    UIElement CartaoMais(string contato)
    {
        var botoes = new WrapPanel { Margin = new Thickness(0, 12, 0, 0) };
        botoes.Children.Add(P.Margem(P.Botao("Trocar avatar", "S.Rosto", clique: () => MainWindow.I.AbrirAvatares()), 0, 0, 10, 10));
        botoes.Children.Add(P.Margem(P.Botao("Atualizar a lista", "S.Atualizar", clique: () => { MainWindow.I.CloseOverlay(); MainWindow.I.AtualizarListaAgora(); }), 0, 0, 10, 10));
        botoes.Children.Add(P.Margem(P.Botao("Sair da conta", "S.Sair", clique: () => MainWindow.I.PerguntarSair()), 0, 0, 10, 10));
        return Cartao("Ajuda e opções", "S.Ajuda", null, Dim($"Dúvidas sobre o pagamento ou a conta? Fale com {contato}."), botoes);
    }
}
