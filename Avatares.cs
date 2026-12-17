using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;

namespace StreamPLAY;

/// <summary>Um avatar do site: o nome do desenho (Avatares.xaml, "Av.{Id}") e as duas cores do fundo em degradê.</summary>
public record Avatar(string Id, string Nome, Color Cor1, Color Cor2);

/// <summary>
/// Os avatares do site (web/js/avatares.js), os mesmos desenhos do Android. O escolhido fica em Store.D.Avatar e, para
/// aparecer nos outros aparelhos da conta, em acessos/{id}/sync/perfil (só o nome, ex.: "pipoca"; "iniciais" = nenhum).
/// </summary>
public static class Avatares
{
    static Avatar A(string id, string nome, uint c1, uint c2) => new(id, nome, P.Cor(c1), P.Cor(c2));

    public static readonly List<Avatar> Todos = new()
    {
        A("sorriso", "Sorriso", 0xFFFF2A35, 0xFF7A0309),
        A("alegria", "Alegria", 0xFF3B82F6, 0xFF0B2A66),
        A("piscada", "Piscadinha", 0xFF22C55E, 0xFF0B4320),
        A("estiloso", "Estiloso", 0xFFFBBF24, 0xFFB45309),
        A("surpresa", "Surpresa", 0xFFA78BFA, 0xFF3B1D8F),
        A("fofura", "Fofura", 0xFFF472B6, 0xFF86104D),
        A("pipoca", "Pipoca", 0xFF1D3557, 0xFF0A1424),
        A("claquete", "Claquete", 0xFF4B5563, 0xFF0F141C),
        A("controle", "Gamer", 0xFF10B981, 0xFF064E3B),
        A("foguete", "Foguete", 0xFF0EA5E9, 0xFF172554),
        A("fantasma", "Fantasma", 0xFF6366F1, 0xFF1E1B4B),
        A("robo", "Robô", 0xFF64748B, 0xFF0F172A),
        A("alien", "Alien", 0xFF84CC16, 0xFF1F3A08),
        A("gato", "Gato", 0xFFFB923C, 0xFF9A3412),
        A("panda", "Panda", 0xFF4ADE80, 0xFF14532D),
        A("coroa", "Realeza", 0xFFBE123C, 0xFF3B0716),
        A("raio", "Raio", 0xFF1E293B, 0xFF020617),
        A("oculos-3d", "Óculos 3D", 0xFFE11D48, 0xFF1D4ED8),
        A("estrela", "Estrela", 0xFFF59E0B, 0xFF92400E),
        A("tv", "TV", 0xFF06B6D4, 0xFF164E63),
    };

    static readonly Dictionary<string, Avatar> Mapa = Todos.ToDictionary(a => a.Id);
    public static Avatar De(string id) => id != null && Mapa.TryGetValue(id, out var a) ? a : null;
    public static bool Existe(string id) => De(id) != null;

    // sem avatar: as iniciais do login no vermelho do StreamPLAY
    static readonly Color Ini1 = P.Cor(0xFFFF2A35), Ini2 = P.Cor(0xFF7A0309);

    public static string Iniciais(string login)
    {
        var s = string.Concat((login ?? "").Split(' ', StringSplitOptions.RemoveEmptyEntries).Take(2).Select(w => char.ToUpperInvariant(w[0])));
        return s.Length > 0 ? s : "U";
    }

    /// <summary>A cor principal do avatar (o topo da área do cliente usa ela no fundo).</summary>
    public static Color CorPrincipal(string id) => De(id)?.Cor1 ?? P.Cor(0xFFE50914);

    /// <summary>Fundo em degradê como o linear-gradient(145deg, cor1, cor2) do site.</summary>
    static Brush Degrade(Color c1, Color c2)
    {
        var b = new LinearGradientBrush(c1, c2, new Point(0.1005, -0.0705), new Point(0.8995, 1.0705));
        b.Freeze();
        return b;
    }

    static readonly Dictionary<string, ImageSource> Desenhos = new();
    static ImageSource Desenho(string id)
    {
        if (Desenhos.TryGetValue(id, out var d)) return d;
        if (Application.Current.TryFindResource("Av." + id) is DrawingImage img)
        {
            if (!img.IsFrozen && img.CanFreeze) img = (DrawingImage)img.GetAsFrozen();
            return Desenhos[id] = img;
        }
        return null;
    }

    /// <summary>O avatar (ou as iniciais do login, se não escolheu nenhum). raio &lt; 0 = redondo.</summary>
    public static FrameworkElement Imagem(string id, string login, double lado, double raio = -1)
    {
        var a = De(id);
        double r = raio < 0 ? lado / 2 : raio;
        var b = new Border
        {
            Width = lado, Height = lado, CornerRadius = new CornerRadius(r),
            Background = a != null ? Degrade(a.Cor1, a.Cor2) : Degrade(Ini1, Ini2),
            Clip = new RectangleGeometry(new Rect(0, 0, lado, lado), r, r),
            SnapsToDevicePixels = true,
        };
        if (a != null && Desenho(a.Id) is { } img) b.Child = new Image { Source = img, Stretch = Stretch.Uniform };
        else b.Child = new TextBlock
        {
            Text = Iniciais(login), Foreground = Brushes.White, FontWeight = FontWeights.ExtraBold, FontSize = Math.Max(9, lado * 0.36),
            HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center,
        };
        return b;
    }
}

/// <summary>Janela de escolher o avatar (sem enviar foto: só os desenhos do app), por cima da tela ou da área do cliente.</summary>
public class AvatarView : UserControl
{
    const double Lado = 84;

    public AvatarView()
    {
        var atual = Avatares.Existe(Store.D.Avatar) ? Store.D.Avatar : null;
        var fundo = new Border { Background = P.B(0xB3000000) };
        fundo.MouseLeftButtonDown += (_, _) => Fechar();

        var titulo = new DockPanel();
        var x = P.Fechar(Fechar);
        DockPanel.SetDock(x, Dock.Right);
        x.VerticalAlignment = VerticalAlignment.Top;
        titulo.Children.Add(x);
        var textos = new StackPanel();
        textos.Children.Add(P.Texto("Escolha o seu avatar", 24, Brushes.White, FontWeights.Bold, quebra: false));
        textos.Children.Add(P.Texto("Ele aparece lá em cima e nos outros aparelhos em que você entrar com esta conta.", 14.5, P.Sub, cima: 4));
        titulo.Children.Add(textos);

        var grade = new WrapPanel { Margin = new Thickness(-7, 18, -7, 0) };
        foreach (var a in Avatares.Todos) grade.Children.Add(Opcao(a.Id, a.Nome, a.Id == atual));
        grade.Children.Add(Opcao(null, "Iniciais", atual == null));

        var corpo = new StackPanel();
        corpo.Children.Add(titulo);
        corpo.Children.Add(grade);
        var painel = new Border
        {
            Child = corpo, Width = 7 * (Lado + 8 + 14) + 2 * 28, Padding = new Thickness(28, 24, 28, 22),
            Background = P.B(0xFF141419), CornerRadius = new CornerRadius(14), BorderBrush = P.B(0x26FFFFFF), BorderThickness = new Thickness(1),
            HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center, Margin = new Thickness(20),
        };
        painel.MouseLeftButtonDown += (_, e) => e.Handled = true;   // clicar no painel não fecha

        // clicar fora do painel fecha (o painel segura o próprio clique)
        var area = new Grid { Background = Brushes.Transparent };
        area.MouseLeftButtonDown += (_, _) => Fechar();
        area.Children.Add(painel);
        var raiz = new Grid();
        raiz.Children.Add(fundo);
        raiz.Children.Add(new ScrollViewer { Content = area, VerticalScrollBarVisibility = ScrollBarVisibility.Auto });
        Content = raiz;
        Focusable = true;
        Loaded += (_, _) => Focus();
    }

    FrameworkElement Opcao(string id, string nome, bool ativo)
    {
        var anel = new Border
        {
            Width = Lado + 8, Height = Lado + 8, CornerRadius = new CornerRadius(Lado * 0.23 + 4),
            BorderThickness = new Thickness(3), BorderBrush = ativo ? P.B(0xB3FFFFFF) : Brushes.Transparent,
            Child = Avatares.Imagem(id, Store.D.Login, Lado, Lado * 0.23),
        };
        var rotulo = P.Texto(nome, 12.5, ativo ? Brushes.White : P.Sub, ativo ? FontWeights.SemiBold : FontWeights.Normal, quebra: false, cima: 5);
        rotulo.HorizontalAlignment = HorizontalAlignment.Center;
        var pilha = new StackPanel { Width = Lado + 8, Margin = new Thickness(7, 0, 7, 14), Background = Brushes.Transparent };
        pilha.Children.Add(anel);
        pilha.Children.Add(rotulo);
        var zoom = new ScaleTransform(1, 1, (Lado + 8) / 2, (Lado + 8) / 2);
        anel.RenderTransform = zoom;
        pilha.MouseEnter += (_, _) => { anel.BorderBrush = Brushes.White; zoom.ScaleX = zoom.ScaleY = 1.05; rotulo.Foreground = Brushes.White; };
        pilha.MouseLeave += (_, _) =>
        {
            anel.BorderBrush = ativo ? P.B(0xB3FFFFFF) : Brushes.Transparent;
            zoom.ScaleX = zoom.ScaleY = 1;
            rotulo.Foreground = ativo ? Brushes.White : P.Sub;
        };
        System.Windows.Automation.AutomationProperties.SetName(pilha, nome);
        return P.Clicavel(pilha, () =>
        {
            MainWindow.I.MudarAvatar(id);
            MainWindow.I.Toast(id != null ? "Avatar trocado!" : "Pronto: voltou para as iniciais.");
            Fechar();
        });
    }

    void Fechar() => MainWindow.I.FecharPorCima(this);
}
