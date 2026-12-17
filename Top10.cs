using System.Globalization;
using System.Net.Http;
using System.Text.Json;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Data;
using System.Windows.Media;

namespace StreamPLAY;

/// <summary>
/// Top 10 da semana (igual ao site e ao Android). Quem conta é o servidor do Pix (playger-pix, top10.js): quantas
/// contas assistiram cada filme e série nos últimos 7 dias, pelo "continuar assistindo" que o PC, o Android e o site
/// sincronizam. Chega só a lista de chaves ("mv:…", "sr:…", as mesmas do app), atualizada a cada 3 horas.
/// </summary>
public static class Top10
{
    // STREAMPLAY_TOP10_URL só existe para testes (servidor local)
    static readonly string Url = Environment.GetEnvironmentVariable("STREAMPLAY_TOP10_URL") is { Length: > 0 } u
        ? u : "http://assistir.tv.streamplaybr.com/top10.json";
    static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(15) };

    public record Dados(List<string> Filmes, List<string> Series, List<string> Geral);

    public static Dados Atual { get; private set; }

    /// <summary>Chegou um Top 10 diferente: as páginas trocam a fileira.</summary>
    public static event Action Mudou;

    static DateTime _ultimo;
    static bool _baixando;

    /// <summary>Baixa o Top 10 se o último tem mais de 3 horas (sem internet: tenta de novo em 5 minutos).</summary>
    public static async Task AtualizarAsync()
    {
        var espera = Atual == null ? TimeSpan.FromMinutes(5) : TimeSpan.FromHours(3);
        if (_baixando || DateTime.Now - _ultimo < espera) return;
        _baixando = true;
        _ultimo = DateTime.Now;
        try
        {
            using var req = new HttpRequestMessage(HttpMethod.Get, Url);
            req.Headers.CacheControl = new System.Net.Http.Headers.CacheControlHeaderValue { NoCache = true };
            using var resp = await Http.SendAsync(req);
            if (!resp.IsSuccessStatusCode) return;
            using var doc = JsonDocument.Parse(await resp.Content.ReadAsStringAsync());
            List<string> L(string n)
            {
                var l = new List<string>();
                if (doc.RootElement.TryGetProperty(n, out var a) && a.ValueKind == JsonValueKind.Array)
                    foreach (var x in a.EnumerateArray()) if (x.ValueKind == JsonValueKind.String && x.GetString() is { Length: > 0 } s) l.Add(s);
                return l;
            }
            var d = new Dados(L("filmes"), L("series"), L("geral"));
            var antes = Atual;
            if (antes != null && antes.Filmes.SequenceEqual(d.Filmes) && antes.Series.SequenceEqual(d.Series) && antes.Geral.SequenceEqual(d.Geral)) return;
            Atual = d;
            Mudou?.Invoke();
        }
        catch (Exception ex) when (ex is HttpRequestException or TaskCanceledException or JsonException) { }
        finally { _baixando = false; }
    }

    /// <summary>Os 10 primeiros do Top que existem na lista deste cliente (quem tem lista própria pula o que não tem).</summary>
    public static List<Item> De(Library lib, Kind? kind)
    {
        var d = Atual;
        var r = new List<Item>();
        if (d == null || lib == null) return r;
        var chaves = kind == Kind.Movie ? d.Filmes : kind == Kind.Series ? d.Series : d.Geral;
        foreach (var k in chaves)
        {
            var it = lib.Get(k);
            if (it == null || it.Kind is not (Kind.Movie or Kind.Series) || r.Contains(it)) continue;
            r.Add(it);
            if (r.Count == 10) break;
        }
        return r;
    }
}

/// <summary>Capa do Top 10: o número grande (contorno branco; vermelho com o mouse em cima) atrás da capa, à esquerda.</summary>
public class CartaoTop10 : Grid
{
    public const double Capa = 168;
    readonly NumeroTop10 _num = new() { HorizontalAlignment = HorizontalAlignment.Left, VerticalAlignment = VerticalAlignment.Bottom, IsHitTestVisible = false };
    readonly ContentPresenter _capa = new() { Width = Capa, HorizontalAlignment = HorizontalAlignment.Right, VerticalAlignment = VerticalAlignment.Top };

    public CartaoTop10()
    {
        Height = Capa * 1.5;
        _capa.ContentTemplate = (DataTemplate)Application.Current.FindResource("PosterCard");
        _capa.SetBinding(ContentPresenter.ContentProperty, new Binding());
        Children.Add(_num);
        Children.Add(_capa);
        _capa.MouseEnter += (_, _) => _num.Destaque = true;
        _capa.MouseLeave += (_, _) => _num.Destaque = false;
        DataContextChanged += (_, _) =>
        {
            if (DataContext is not Card c) return;
            Width = Capa * (c.Posicao == 10 ? 2.02 : 1.62);
            _num.Texto = c.Posicao.ToString(CultureInfo.InvariantCulture);
            _num.Width = Width - Capa + 40;
            _num.Height = Height;
        };
    }
}

/// <summary>O número do Top 10 (contorno por baixo e o miolo escuro por cima, como o paint-order: stroke fill do site).</summary>
public class NumeroTop10 : FrameworkElement
{
    static readonly Typeface Fonte = new(new FontFamily("Segoe UI"), FontStyles.Normal, FontWeights.Black, FontStretches.Normal);
    static readonly Brush Miolo = P.B(0xFF0B0B0E), Contorno = P.B(0xD1FFFFFF), ContornoDestaque = P.B(0xFFFF2A35);
    string _texto = "";
    bool _destaque;

    public string Texto { get => _texto; set { _texto = value ?? ""; InvalidateVisual(); } }
    public bool Destaque { get => _destaque; set { if (_destaque == value) return; _destaque = value; InvalidateVisual(); } }

    protected override void OnRender(DrawingContext dc)
    {
        if (_texto.Length == 0) return;
        double tam = CartaoTop10.Capa * 1.38, espaco = tam * (_texto.Length > 1 ? -0.14 : -0.09), x = 0;
        double dpi = VisualTreeHelper.GetDpi(this).PixelsPerDip;
        var grupo = new GeometryGroup { FillRule = FillRule.Nonzero };
        foreach (var ch in _texto)
        {
            var ft = new FormattedText(ch.ToString(), CultureInfo.InvariantCulture, FlowDirection.LeftToRight, Fonte, tam, Brushes.White, dpi);
            var g = ft.BuildGeometry(new Point(x, 0));
            grupo.Children.Add(g);
            x += ft.WidthIncludingTrailingWhitespace + espaco;
        }
        var b = grupo.Bounds;
        if (b.IsEmpty) return;
        const double traco = 10;
        // encostado embaixo e à esquerda (o contorno inteiro aparece)
        grupo.Transform = new TranslateTransform(traco / 2 + 2 - b.Left, ActualHeight - traco / 2 - 1 - b.Bottom);
        dc.DrawGeometry(null, new Pen(_destaque ? ContornoDestaque : Contorno, traco) { LineJoin = PenLineJoin.Round }, grupo);
        dc.DrawGeometry(Miolo, null, grupo);
    }
}
