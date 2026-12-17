using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Shapes;
using Path = System.Windows.Shapes.Path;

namespace StreamPLAY;

/// <summary>
/// Peças de tela montadas no código (área do cliente, escolher o avatar, menu do perfil): as cores e os botões são os
/// mesmos do resto do app (Theme.xaml) e do Android (ui/Tema.kt).
/// </summary>
static class P
{
    public static readonly SolidColorBrush Sub = B(0xFFB3B3BC), Dim = B(0xFF8A8A94), Verde = B(0xFF46D369), Vermelho = B(0xFFE50914),
        VermelhoClaro = B(0xFFFF2A35), Borda = B(0x33FFFFFF), Amarelo = B(0xFFF5C518), Azul = B(0xFF60A5FA), Perigo = B(0xFFDC2626),
        Cartao = B(0xFF19191F), Fundo = B(0xFF111116), Escuro = B(0xFF101015), Branco = B(0xFFFFFFFF);

    public static Color Cor(uint argb) => Color.FromArgb((byte)(argb >> 24), (byte)(argb >> 16), (byte)(argb >> 8), (byte)argb);

    public static SolidColorBrush B(uint argb)
    {
        var b = new SolidColorBrush(Cor(argb));
        b.Freeze();
        return b;
    }

    /// <summary>A mesma cor, mais transparente (a = 0..1).</summary>
    public static SolidColorBrush Alfa(SolidColorBrush b, double a)
    {
        var c = b.Color;
        var n = new SolidColorBrush(Color.FromArgb((byte)Math.Round(255 * a), c.R, c.G, c.B));
        n.Freeze();
        return n;
    }

    public static T Rec<T>(string chave) => (T)Application.Current.FindResource(chave);

    public static TextBlock Texto(string t, double tam = 14, Brush cor = null, FontWeight? peso = null, bool quebra = true, double cima = 0)
    {
        var tb = new TextBlock
        {
            Text = t, FontSize = tam, Foreground = cor ?? Sub, FontWeight = peso ?? FontWeights.Normal,
            TextWrapping = quebra ? TextWrapping.Wrap : TextWrapping.NoWrap, TextTrimming = TextTrimming.CharacterEllipsis,
            Margin = new Thickness(0, cima, 0, 0),
        };
        if (quebra) tb.LineHeight = tam * 1.42;
        return tb;
    }

    /// <summary>Ícone da grade 24x24: "S.*" (do site, preenchido) ou "G.*" (do app, contorno).</summary>
    public static FrameworkElement Icone(string chave, double tam, Brush cor, double traco = 2)
    {
        var p = new Path { Data = Rec<Geometry>(chave), Width = 24, Height = 24 };
        if (chave.StartsWith("S.")) p.Fill = cor;
        else
        {
            p.Stroke = cor;
            p.StrokeThickness = traco;
            p.StrokeStartLineCap = p.StrokeEndLineCap = PenLineCap.Round;
            p.StrokeLineJoin = PenLineJoin.Round;
        }
        return new Viewbox { Width = tam, Height = tam, Child = p, VerticalAlignment = VerticalAlignment.Center };
    }

    public static StackPanel Linha(params UIElement[] filhos)
    {
        var s = new StackPanel { Orientation = Orientation.Horizontal };
        foreach (var f in filhos) if (f != null) s.Children.Add(f);
        return s;
    }

    /// <summary>Botão do app: cinza (GhostBtn) ou vermelho (Primary), com ícone opcional à esquerda.</summary>
    public static Button Botao(string texto, string icone = null, bool primario = false, Action clique = null, double tam = 14.5)
    {
        var b = new Button
        {
            Style = Rec<Style>(primario ? "Primary" : "GhostBtn"),
            FontSize = tam, FontWeight = FontWeights.SemiBold,
            Padding = primario ? new Thickness(20, 11, 22, 11) : new Thickness(15, 9, 17, 9),
        };
        UI.SetRadius(b, new CornerRadius(6));
        var tb = new TextBlock { Text = texto, VerticalAlignment = VerticalAlignment.Center };
        b.Content = icone == null ? tb : Linha(Margem(Icone(icone, tam + 4, Brushes.White), 0, 0, 8, 0), tb);
        System.Windows.Automation.AutomationProperties.SetName(b, texto);
        if (clique != null) b.Click += (_, _) => clique();
        return b;
    }

    /// <summary>Botão redondo de fechar (o mesmo das Configurações).</summary>
    public static Button Fechar(Action clique, double lado = 36)
    {
        var b = new Button
        {
            Style = Rec<Style>("Round"), Width = lado, Height = lado,
            Content = new Path { Style = Rec<Style>("IcoS"), Data = Rec<Geometry>("G.Close"), StrokeThickness = 2.6 },
        };
        System.Windows.Automation.AutomationProperties.SetName(b, "Fechar");
        b.Click += (_, _) => clique();
        return b;
    }

    public static T Margem<T>(T el, double e, double c, double d, double b) where T : FrameworkElement
    {
        el.Margin = new Thickness(e, c, d, b);
        return el;
    }

    /// <summary>Caixinha arredondada (fundo + borda).</summary>
    public static Border Caixa(UIElement filho, Brush fundo, double raio = 10, Brush borda = null, double pad = 14)
    {
        return new Border
        {
            Child = filho, Background = fundo, CornerRadius = new CornerRadius(raio), Padding = new Thickness(pad),
            BorderBrush = borda, BorderThickness = new Thickness(borda == null ? 0 : 1),
        };
    }

    /// <summary>Pílula pequena (contagem, "online", situação da conta).</summary>
    public static Border Pilula(string texto, Brush cor, Brush fundo, string icone = null, double tam = 12)
    {
        var tb = new TextBlock { Text = texto, Foreground = cor, FontSize = tam, FontWeight = FontWeights.Bold, VerticalAlignment = VerticalAlignment.Center };
        return new Border
        {
            Background = fundo, CornerRadius = new CornerRadius(99), Padding = new Thickness(9, 2, 9, 3), VerticalAlignment = VerticalAlignment.Center,
            Child = icone == null ? tb : Linha(Margem(Icone(icone, tam + 2, cor), 0, 0, 4, 0), tb),
        };
    }

    /// <summary>Bolinha verde piscando ("esperando o pagamento").</summary>
    public static Ellipse Pulso()
    {
        var e = new Ellipse { Width = 10, Height = 10, Fill = Verde, VerticalAlignment = VerticalAlignment.Center };
        e.BeginAnimation(UIElement.OpacityProperty, new DoubleAnimation(1, 0.25, TimeSpan.FromMilliseconds(800)) { AutoReverse = true, RepeatBehavior = RepeatBehavior.Forever });
        return e;
    }

    /// <summary>
    /// Deixa um desenho qualquer (cartão de opção, avatar, categoria) clicável: vira o conteúdo de um botão sem aparência
    /// própria (o desenho cuida do efeito do mouse), que o leitor de tela e a automação enxergam como botão.
    /// </summary>
    public static Button Clicavel(FrameworkElement el, Action clique)
    {
        var b = new Button
        {
            Content = el, Template = Simples, Cursor = Cursors.Hand, Focusable = false, Margin = el.Margin,
            HorizontalAlignment = el.HorizontalAlignment, VerticalAlignment = el.VerticalAlignment,
        };
        System.Windows.Automation.AutomationProperties.SetName(b, System.Windows.Automation.AutomationProperties.GetName(el));
        el.Margin = new Thickness(0);
        b.Click += (_, _) => clique();
        return b;
    }

    static readonly ControlTemplate Simples = CriarSimples();
    static ControlTemplate CriarSimples()
    {
        var t = new ControlTemplate(typeof(Button)) { VisualTree = new FrameworkElementFactory(typeof(ContentPresenter)) };
        t.Seal();
        return t;
    }
}
