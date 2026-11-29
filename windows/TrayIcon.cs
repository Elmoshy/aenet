using System.Windows;
using Drawing = System.Drawing;
using Forms = System.Windows.Forms;

namespace BatV2;

/// Icon in the notification area (next to the clock): left click opens the window, right click has Open and Exit
public sealed class Tray : IDisposable
{
    readonly Forms.NotifyIcon icon;
    readonly Forms.ToolStripMenuItem status;

    public event Action OpenRequested;
    public event Action ExitRequested;

    public Tray()
    {
        Drawing.Icon ico = null;
        try
        {
            var sri = Application.GetResourceStream(new Uri("pack://application:,,,/icon.ico"));
            using (var s = sri.Stream) ico = new Drawing.Icon(s, Forms.SystemInformation.SmallIconSize);
        }
        catch { }
        if (ico == null) ico = Drawing.SystemIcons.Application;

        var menu = new Forms.ContextMenuStrip
        {
            Renderer = new Forms.ToolStripProfessionalRenderer(new DarkColors()),
            BackColor = Drawing.Color.FromArgb(11, 11, 11),
            ForeColor = Drawing.Color.White,
            ShowImageMargin = false,
            Font = new Drawing.Font("Segoe UI", 10f)
        };
        var open = new Forms.ToolStripMenuItem("Open ÆNET") { ForeColor = Drawing.Color.White };
        status = new Forms.ToolStripMenuItem("Disconnected") { Enabled = false };
        var exit = new Forms.ToolStripMenuItem("Exit") { ForeColor = Drawing.Color.White };
        menu.Items.Add(open);
        menu.Items.Add(status);
        menu.Items.Add(new Forms.ToolStripSeparator());
        menu.Items.Add(exit);
        open.Click += (_, _) => OpenRequested?.Invoke();
        exit.Click += (_, _) => ExitRequested?.Invoke();

        icon = new Forms.NotifyIcon { Icon = ico, Text = "ÆNET", Visible = true, ContextMenuStrip = menu };
        icon.MouseClick += (_, e) => { if (e.Button == Forms.MouseButtons.Left) OpenRequested?.Invoke(); };
    }

    public void SetStatus(string text)
    {
        status.Text = text;
        var tip = "ÆNET - " + text;
        icon.Text = tip.Length > 60 ? tip.Substring(0, 60) : tip;      // the tooltip is limited to 63 characters
    }

    public void Balloon(string title, string text) => icon.ShowBalloonTip(2500, title, text, Forms.ToolTipIcon.Info);

    public void Dispose()
    {
        icon.Visible = false;
        icon.Dispose();
    }

    sealed class DarkColors : Forms.ProfessionalColorTable
    {
        static Drawing.Color C(int r, int g, int b) => Drawing.Color.FromArgb(r, g, b);
        public override Drawing.Color ToolStripDropDownBackground => C(11, 11, 11);
        public override Drawing.Color ImageMarginGradientBegin => C(11, 11, 11);
        public override Drawing.Color ImageMarginGradientMiddle => C(11, 11, 11);
        public override Drawing.Color ImageMarginGradientEnd => C(11, 11, 11);
        public override Drawing.Color MenuBorder => C(38, 38, 38);
        public override Drawing.Color MenuItemBorder => C(38, 38, 38);
        public override Drawing.Color MenuItemSelected => C(30, 30, 30);
        public override Drawing.Color MenuItemSelectedGradientBegin => C(30, 30, 30);
        public override Drawing.Color MenuItemSelectedGradientEnd => C(30, 30, 30);
        public override Drawing.Color MenuItemPressedGradientBegin => C(30, 30, 30);
        public override Drawing.Color MenuItemPressedGradientMiddle => C(30, 30, 30);
        public override Drawing.Color MenuItemPressedGradientEnd => C(30, 30, 30);
        public override Drawing.Color SeparatorDark => C(38, 38, 38);
        public override Drawing.Color SeparatorLight => C(38, 38, 38);
    }
}
