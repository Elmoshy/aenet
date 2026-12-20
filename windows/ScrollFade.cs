using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;

namespace BatV2;

/// Every scroll surface in this app hides its scrollbar, like the server list. The wheel and the
/// keyboard still scroll them; the fade at the bottom edge is the only sign that there is more below.
public static class ScrollFade
{
    /// A gradient from nothing to the surface's own colour, sitting on the bottom edge of its container.
    public static Border Make(double height, string background)
    {
        var c = (Color)ColorConverter.ConvertFromString(background);
        return new Border
        {
            Height = height, VerticalAlignment = VerticalAlignment.Bottom, IsHitTestVisible = false,
            Visibility = Visibility.Collapsed,
            Background = new LinearGradientBrush(Color.FromArgb(0, c.R, c.G, c.B), c, 90)
        };
    }

    public static void Attach(ScrollViewer scroll, Border fade)
    {
        void Update() => Show(fade, scroll.ScrollableHeight - scroll.VerticalOffset > 0.5);
        scroll.ScrollChanged += (_, __) => Update();
        scroll.SizeChanged += (_, __) => Update();
        scroll.Loaded += (_, __) => Update();
        Update();
    }

    /// a text box scrolls with its own scroll viewer inside, and ScrollChanged bubbles up to the box
    public static void Attach(TextBox box, Border fade)
    {
        ScrollViewer scroll = null;
        void Update()
        {
            if (scroll == null) scroll = Find(box);
            if (scroll == null) return;
            Show(fade, scroll.ScrollableHeight - scroll.VerticalOffset > 0.5);
        }
        box.AddHandler(ScrollViewer.ScrollChangedEvent, new ScrollChangedEventHandler((_, __) => Update()));
        box.SizeChanged += (_, __) => Update();
        box.Loaded += (_, __) => Update();
        Update();
    }

    static void Show(Border fade, bool more) => fade.Visibility = more ? Visibility.Visible : Visibility.Collapsed;

    static ScrollViewer Find(DependencyObject root)
    {
        for (int i = 0; i < VisualTreeHelper.GetChildrenCount(root); i++)
        {
            var child = VisualTreeHelper.GetChild(root, i);
            if (child is ScrollViewer sv) return sv;
            var found = Find(child);
            if (found != null) return found;
        }
        return null;
    }
}
