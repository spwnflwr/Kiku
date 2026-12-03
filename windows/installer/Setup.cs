// installer screens, mac-style bc windows installers look like shit
using System;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Markup;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using Microsoft.Tools.WindowsInstallerXml.Bootstrapper;

[assembly: BootstrapperApplication(typeof(Kiku.Setup.KikuSetup))]

namespace Kiku.Setup
{
    // burn glue
    public class KikuSetup : BootstrapperApplication
    {
        Dispatcher ui;
        Screens screens;
        string version = "";
        string otherVersion = "";
        bool present, older, newer;
        string folder;
        // installed folder
        string installedAt;
        LaunchAction running;
        int lastPercent = -1;
        string problem;
        int exitCode;
        // step 0 unpack 1 verify 2 install
        int step = -1;
        int lastStepPercent = -1;
        // for MB/s + time left
        readonly Stopwatch unpacking = new Stopwatch();
        // sha mismatch = someone fucked with the msi
        volatile bool damaged;

        // default folder
        internal string UsualFolder { get; private set; }

        protected override void Run()
        {
            SetProcessDPIAware(); // dpi aware or it looks blurry as hell
            ui = Dispatcher.CurrentDispatcher;
            version = Short(Engine.VersionVariables["WixBundleVersion"]);
            DetectBegin += (s, e) => { if (e.Installed) present = true; };
            DetectRelatedBundle += (s, e) => Related(e.Operation, e.Version);
            DetectRelatedMsiPackage += (s, e) => Related(e.Operation, e.Version);
            DetectPackageComplete += (s, e) => { if (e.PackageId == "Kiku" && e.State == PackageState.Present) present = true; };
            DetectComplete += (s, e) => OnUi(() => Detected(e.Status));
            PlanComplete += (s, e) =>
            {
                if (e.Status >= 0) Engine.Apply(screens == null ? IntPtr.Zero : screens.Handle);
                else OnUi(() => Finished(e.Status));
            };
            // 3 steps, each its share of the bar
            CacheAcquireProgress += (s, e) =>
            {
                Report(e.OverallPercentage * 0.25);
                if (!unpacking.IsRunning) unpacking.Start();
                Step(0, e.OverallPercentage, Unpacked(e.Progress, e.Total));
                e.Result = Result.Ok;
            };
            ExecutePackageBegin += (s, e) =>
            {
                if (running != LaunchAction.Uninstall && e.PackageId == "Kiku" && e.ShouldExecute) e.Result = Verify();
            };
            ExecuteProgress += (s, e) =>
            {
                if (running == LaunchAction.Uninstall) Report(e.OverallPercentage);
                else
                {
                    Report(35 + e.OverallPercentage * 0.65);
                    Step(2, e.OverallPercentage, (older ? "Swapping in the new Kiku" : "Putting Kiku in place") + " · " + e.OverallPercentage + "%");
                }
                e.Result = Result.Ok;
            };
            Error += (s, e) => { if (!string.IsNullOrEmpty(e.ErrorMessage)) problem = e.ErrorMessage; };
            ApplyComplete += (s, e) => OnUi(() => Finished(e.Status));

            UsualFolder = Engine.FormatString(Engine.StringVariables["InstallFolder"]).TrimEnd('\\');
            folder = UsualFolder;
            // InstallFolder= from cmdline, burn 3 ignores it lol so we parse it ourselves
            foreach (string arg in Command.GetCommandLineArgs())
            {
                if (!arg.StartsWith("InstallFolder=", StringComparison.OrdinalIgnoreCase)) continue;
                string asked = arg.Substring("InstallFolder=".Length).Trim('"').TrimEnd('\\');
                if (Path.IsPathRooted(asked)) folder = asked;
            }
            // update in place
            installedAt = InstalledFolder(Engine.StringVariables["KikuUpgradeCode"]);
            if (installedAt != null) folder = installedAt;
            if (Command.Display == Display.Full || Command.Display == Display.Passive) screens = new Screens(this, Command.Display == Display.Passive);
            Engine.Detect();
            Dispatcher.Run();
            Engine.Quit(exitCode);
        }

        const int Cancelled = unchecked((int)0x80070642); // user bailed

        void OnUi(Action action) { ui.BeginInvoke(action); }

        static string Short(Version v) { return v == null ? "" : v.Build > 0 ? v.ToString(3) : v.ToString(2); }

        void Related(RelatedOperation operation, Version other)
        {
            if (operation == RelatedOperation.Downgrade) newer = true;
            else if (operation == RelatedOperation.MajorUpgrade || operation == RelatedOperation.MinorUpdate) older = true;
            else return;
            otherVersion = Short(other);
        }

        void Detected(int status)
        {
            if (status < 0) { Finished(status); return; }
            bool removing = Command.Action == LaunchAction.Uninstall;
            if (screens == null || screens.Passive)
            {
                if (newer && !removing) { exitCode = 1638; Leave(); } // newer one installed already, chill
                else Start(removing ? LaunchAction.Uninstall : LaunchAction.Install);
                return;
            }
            if (removing) screens.AskRemove(KikuIsOpen());
            else if (newer) screens.ShowNewer(otherVersion, version);
            else if (present) screens.ShowAlready(version);
            else screens.ShowWelcome(older, otherVersion, version, KikuIsOpen());
        }

        // screen actions

        internal string Folder
        {
            get { return folder; }
            set { folder = value; }
        }

        internal void Start(LaunchAction action)
        {
            running = action;
            damaged = false;
            problem = null;
            lastPercent = -1;
            step = -1;
            lastStepPercent = -1;
            unpacking.Reset();
            // uninstall only ever names the real folder. msi deletes WHATEVER its told, we learned that the hard way. dont fuck with this
            Engine.StringVariables["InstallFolder"] = action == LaunchAction.Uninstall ? installedAt ?? "" : folder;
            if (screens != null) screens.ShowWorking(action == LaunchAction.Uninstall, older, otherVersion, version);
            var thread = new Thread(() =>
            {
                QuitKiku(folder); // cant replace kiku while its running, even in the tray
                OnUi(() => Engine.Plan(action)); // ui thread
            });
            thread.IsBackground = true;
            thread.Start();
        }

        internal void Leave() { ui.InvokeShutdown(); }

        internal void OpenKiku()
        {
            try
            {
                var start = new ProcessStartInfo(Path.Combine(folder, "Kiku.exe"));
                start.UseShellExecute = true;
                start.WorkingDirectory = folder;
                Process.Start(start);
            }
            catch (Exception) { } // whatever, start menu has it anyway
        }

        internal void ShowLog()
        {
            try { Process.Start(Engine.StringVariables["WixBundleLog"]); }
            catch (Exception) { }
        }

        internal bool KikuIsOpen() { return KikusIn(folder).Length > 0; }

        // progress + end

        void Report(double percent)
        {
            int whole = (int)percent;
            if (screens == null || whole == lastPercent) return;
            lastPercent = whole;
            OnUi(() => screens.Progress(percent));
        }

        void Finished(int status)
        {
            exitCode = status >= 0 ? 0 : status & 0xFFFF; // the actual windows error buried in burn's hresult crap
            if (screens == null) { Leave(); return; }
            bool removing = running == LaunchAction.Uninstall;
            if (status >= 0 && !removing)
            {
                // tick last step, let the logo finish building
                screens.Progress(100);
                screens.PhaseDone(2, null);
                var pause = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(900) };
                pause.Tick += (s, e) => { pause.Stop(); screens.ShowDone(false, older); };
                pause.Start();
            }
            else if (status >= 0) screens.ShowDone(true, older);
            else if (damaged) screens.ShowFailed(false, "This copy of the installer doesn't match its SHA-256 fingerprint, so nothing was installed. Download Kiku again.", status);
            else if (status == Cancelled) screens.Close(); // nothing changed
            else screens.ShowFailed(removing, problem, status);
        }

        // advance steps, burn threads
        void Step(int index, double percent, string note)
        {
            if (screens == null || running == LaunchAction.Uninstall) return;
            int whole = (int)percent;
            if (index == step && whole == lastStepPercent) return;
            bool moved = index > step;
            int from = step;
            if (index >= step) { step = index; lastStepPercent = whole; } else return; // burn's phases overlap like idiots, never go backwards
            OnUi(() =>
            {
                if (moved) for (int i = Math.Max(from, 0); i < index; i++) screens.PhaseDone(i, null);
                screens.PhaseActive(index, percent / 100, note);
            });
        }

        // "34.2 of 77.9 MB · 120.5 MB/s · 1 s left"
        string Unpacked(long done, long total)
        {
            string line = Mb(done) + " of " + Mb(total) + " MB";
            double seconds = unpacking.Elapsed.TotalSeconds;
            if (done <= 0 || total <= done || seconds < 0.2) return line;
            double speed = done / seconds;
            return line + " · " + Speed(speed) + " · " + Left((total - done) / speed);
        }

        static string Mb(long bytes) { return (bytes / 1048576.0).ToString("0.0", System.Globalization.CultureInfo.InvariantCulture); }

        static string Speed(double perSecond)
        {
            return perSecond >= 1048576 ? Mb((long)perSecond) + " MB/s" : Math.Max(1, (long)(perSecond / 1024)) + " KB/s";
        }

        // same wording as kiku's downloads
        static string Left(double seconds)
        {
            if (seconds < 60) return Math.Max(1, (int)Math.Ceiling(seconds)) + " s left";
            return seconds < 3600 ? (int)((seconds + 30) / 60) + " min left" : "over an hour left";
        }

        // verify msi sha256, trust nobody
        Result Verify()
        {
            Step(1, 0, "Reading its SHA-256 fingerprint");
            string expected = Variable("KikuMsiSha256");
            string cache = Variable("KikuMsiCache");
            string msi = null;
            if (!string.IsNullOrEmpty(expected) && !string.IsNullOrEmpty(cache))
            {
                string folder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Package Cache", cache);
                if (Directory.Exists(folder)) msi = Directory.GetFiles(folder, "*.msi").FirstOrDefault();
            }
            if (msi == null)
            {
                Engine.Log(LogLevel.Standard, "Kiku: found no copy of the MSI to check the SHA-256 of; Burn's own check stands.");
                Done(1, "Windows Installer checked it instead");
                return Result.Ok;
            }
            try
            {
                using (var sha = SHA256.Create())
                using (var file = File.OpenRead(msi))
                {
                    var buffer = new byte[1 << 20];
                    long total = Math.Max(file.Length, 1), read = 0;
                    int n;
                    while ((n = file.Read(buffer, 0, buffer.Length)) > 0)
                    {
                        sha.TransformBlock(buffer, 0, n, null, 0);
                        read += n;
                        double percent = read * 100.0 / total;
                        Report(25 + percent * 0.1);
                        Step(1, percent, "Reading its SHA-256 fingerprint · " + (int)percent + "%");
                    }
                    sha.TransformFinalBlock(buffer, 0, 0);
                    string actual = BitConverter.ToString(sha.Hash).Replace("-", "").ToLowerInvariant();
                    Engine.Log(LogLevel.Standard, "Kiku: SHA-256 of " + msi + " is " + actual + ", built as " + expected.ToLowerInvariant());
                    if (actual != expected.ToLowerInvariant())
                    {
                        damaged = true;
                        return Result.Cancel;
                    }
                    Done(1, "SHA-256 matches · " + actual.Substring(0, 8));
                }
            }
            catch (IOException ex)
            {
                Engine.Log(LogLevel.Standard, "Kiku: couldn't read " + msi + " to check its SHA-256: " + ex.Message);
                Done(1, "Windows Installer checked it instead");
            }
            return Result.Ok;
        }

        void Done(int index, string note)
        {
            if (screens != null) OnUi(() => screens.PhaseDone(index, note));
        }

        string Variable(string name)
        {
            try { return Engine.StringVariables.Contains(name) ? Engine.StringVariables[name] : null; }
            catch (Exception) { return null; }
        }

        // windows

        // ask kiku nicely to quit, kill it if it doesnt
        static void QuitKiku(string folder)
        {
            var open = KikusIn(folder);
            if (open.Length == 0) return;
            try
            {
                string data = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "Kiku");
                File.WriteAllText(Path.Combine(data, "quit-request"), "installer");
            }
            catch (Exception) { }
            foreach (var process in open)
            {
                try
                {
                    if (!process.WaitForExit(6000))
                    {
                        process.Kill();
                        process.WaitForExit(5000);
                    }
                }
                catch (Exception) { }
            }
        }

        // only our Kiku.exe, leave other shit alone
        static Process[] KikusIn(string folder)
        {
            string inside = Path.GetFullPath(folder).TrimEnd('\\') + "\\";
            return Process.GetProcessesByName("Kiku").Where(p =>
            {
                string path = ImagePath(p);
                return path != null && path.StartsWith(inside, StringComparison.OrdinalIgnoreCase);
            }).ToArray();
        }

        static string ImagePath(Process process)
        {
            IntPtr handle = OpenProcess(0x1000, false, process.Id); // limited info access
            if (handle == IntPtr.Zero) return null;
            try
            {
                var name = new StringBuilder(1024);
                int size = name.Capacity;
                return QueryFullProcessImageName(handle, 0, name, ref size) ? name.ToString() : null;
            }
            finally { CloseHandle(handle); }
        }

        static string InstalledFolder(string upgradeCode)
        {
            var product = new StringBuilder(39);
            for (int i = 0; MsiEnumRelatedProducts(upgradeCode, 0, i, product) == 0; i++)
            {
                string location = InstallLocation(product.ToString());
                if (!string.IsNullOrEmpty(location)) return location;
            }
            return null;
        }

        static string InstallLocation(string productCode)
        {
            var value = new StringBuilder(1024);
            int size = value.Capacity;
            if (MsiGetProductInfo(productCode, "InstallLocation", value, ref size) != 0 || size == 0) return null;
            return value.ToString().TrimEnd('\\');
        }

        [DllImport("user32.dll")] static extern bool SetProcessDPIAware();
        [DllImport("kernel32.dll")] static extern IntPtr OpenProcess(int access, bool inherit, int id);
        [DllImport("kernel32.dll", CharSet = CharSet.Unicode)] static extern bool QueryFullProcessImageName(IntPtr process, int flags, StringBuilder name, ref int size);
        [DllImport("kernel32.dll")] static extern bool CloseHandle(IntPtr handle);
        [DllImport("msi.dll", CharSet = CharSet.Unicode)] static extern int MsiEnumRelatedProducts(string upgradeCode, int reserved, int index, StringBuilder productCode);
        [DllImport("msi.dll", CharSet = CharSet.Unicode)] static extern int MsiGetProductInfo(string product, string property, StringBuilder value, ref int size);
    }

    // window
    public class Screens
    {
        readonly KikuSetup setup;
        readonly Window window;
        readonly FrameworkElement shell;
        FrameworkElement page;
        Button focusOn;
        Action escape, askLeft, askRight, askLink;
        bool working, closing;
        // step rows
        readonly System.Collections.Generic.List<PhaseRow> phases = new System.Collections.Generic.List<PhaseRow>();
        readonly BuildCard build;
        // burn wants the hwnd from its own thread, ok
        public IntPtr Handle;
        public readonly bool Passive;
        // reduce motion
        internal static readonly bool Motion = SystemParameters.ClientAreaAnimation;

        public Screens(KikuSetup setup, bool passive)
        {
            this.setup = setup;
            Passive = passive;
            var assembly = typeof(Screens).Assembly;
            using (var xaml = assembly.GetManifestResourceStream("Setup.xaml")) shell = (FrameworkElement)XamlReader.Load(xaml);
            window = new Window();
            window.Title = "Kiku";
            window.WindowStyle = WindowStyle.None;
            window.AllowsTransparency = true;
            window.Background = Brushes.Transparent;
            window.ResizeMode = ResizeMode.NoResize;
            window.SizeToContent = SizeToContent.WidthAndHeight;
            window.WindowStartupLocation = WindowStartupLocation.CenterScreen;
            window.Content = shell;
            using (var png = assembly.GetManifestResourceStream("kiku.png")) window.Icon = BitmapFrame.Create(png, BitmapCreateOptions.None, BitmapCacheOption.OnLoad);

            Click("Install", () => setup.Start(LaunchAction.Install));
            Click("ChooseFolder", ShowFolder);
            Click("Browse", Browse);
            Click("UsualFolder", () => Find<TextBox>("FolderPath").Text = setup.UsualFolder);
            Click("FolderDone", FolderDone);
            Click("NotNow", Close);
            Click("OpenKiku", () => { setup.OpenKiku(); Close(); });
            Click("DoneClose", Close);
            Click("AskLeft", () => askLeft());
            Click("AskRight", () => askRight());
            Click("AskLink", () => askLink());
            Click("CloseButton", () => escape());
            // both just hide it, the update keeps going and pops back when done
            Click("Hide", Hide);
            Click("CardHide", Hide);
            build = new BuildCard(shell);

            window.SourceInitialized += (s, e) => Handle = new WindowInteropHelper(window).Handle;
            window.MouseLeftButtonDown += (s, e) => { if (!working && e.ButtonState == MouseButtonState.Pressed) window.DragMove(); };
            window.KeyDown += (s, e) => { if (e.Key == Key.Escape) { e.Handled = true; escape(); } };
            window.Closing += (s, e) => { if (working) e.Cancel = true; }; // alt+f4 mid-update = half a kiku. nope
            window.Closed += (s, e) => setup.Leave();
            escape = Close;

            window.Show();
            Animate(shell, UIElement.OpacityProperty, 1, 320);
            var scale = Find<ScaleTransform>("ShellScale");
            if (!Motion) scale.ScaleX = scale.ScaleY = 1;
            Animate(scale, ScaleTransform.ScaleXProperty, 1, 520, 0, Spring());
            Animate(scale, ScaleTransform.ScaleYProperty, 1, 520, 0, Spring());
        }

        // pages

        public void ShowWelcome(bool update, string from, string to, bool kikuOpen)
        {
            Find<TextBlock>("WelcomeLine").Text = update
                ? "Kiku " + to + " is here. Your music and playlists stay as they are."
                : "A music player for the music you own.";
            var install = Find<Button>("Install");
            install.Content = update ? "Update" : "Install";
            // update = old folder
            Find<Button>("ChooseFolder").Visibility = update ? Visibility.Collapsed : Visibility.Visible;
            escape = Close;
            Show("Welcome", 0, install, kikuOpen
                ? "Kiku is open. It will close for a moment while it " + (update ? "updates." : "installs.")
                : update ? "Version " + from + " to " + to : "Version " + to);
        }

        void ShowFolder()
        {
            Find<TextBox>("FolderPath").Text = setup.Folder;
            escape = () =>
            {
                escape = Close;
                Show("Welcome", -1, Find<Button>("Install"), null);
            };
            Show("Folder", 1, Find<Button>("FolderDone"), "");
        }

        void FolderDone()
        {
            string chosen = Find<TextBox>("FolderPath").Text.Trim();
            try
            {
                if (!Path.IsPathRooted(chosen)) throw new ArgumentException("not a whole path");
                chosen = Path.GetFullPath(chosen).TrimEnd('\\');
            }
            catch (Exception)
            {
                Find<TextBox>("FolderPath").Text = setup.Folder; // not a real folder, nope
                return;
            }
            setup.Folder = chosen;
            escape = Close;
            Show("Welcome", -1, Find<Button>("Install"), "Kiku goes in " + chosen);
        }

        void Browse()
        {
            string picked = Picker.PickFolder(Handle, Find<TextBox>("FolderPath").Text);
            if (picked == null) return;
            // add a Kiku subfolder so we dont shit all over their folder
            if (!string.Equals(Path.GetFileName(picked.TrimEnd('\\')), "Kiku", StringComparison.OrdinalIgnoreCase)) picked = Path.Combine(picked, "Kiku");
            Find<TextBox>("FolderPath").Text = picked;
        }

        // like a real updater: no cancel, esc does nothing. hiding is fine
        public void ShowWorking(bool removing, bool update, string from, string to)
        {
            working = true;
            Find<TextBlock>("WorkingEyebrow").Text = (removing ? "Removing v" : update ? "Updating to v" : "Installing v") + to;
            Find<TextBlock>("WorkingTitle").Text = removing ? "Removing Kiku." : "Almost there.";
            Find<TextBlock>("WorkingLine").Visibility = removing ? Visibility.Visible : Visibility.Collapsed;
            Find<Button>("Hide").Content = removing ? "Hide, keep removing" : update ? "Hide, keep updating" : "Hide, keep installing";
            BuildPhases(removing ? new string[0][] : new[]
            {
                new[] { "Unpacking", "Kiku comes inside this installer", "Everything is on this PC" },
                new[] { "Checking", "Makes sure it's the real Kiku", "SHA-256 matches" },
                new[] { update ? "Updating" : "Installing", "Takes a few seconds", update ? "The new Kiku is in place" : "Kiku is in place" },
            });
            if (!removing) PhaseActive(0, 0, null);
            build.Start(
                removing ? "Removing" : update ? "Updating" : "Installing",
                update && !removing && from != "" ? "Version " + from + " to " + to : "Version " + to,
                removing);
            escape = () => { };
            Show("Working", 1, null, "");
        }

        public void Progress(double percent)
        {
            if (working) build.To(percent);
        }

        void Hide() { window.WindowState = WindowState.Minimized; }

        // hidden mid-install = pop back for the result
        void Restore()
        {
            if (window.WindowState != WindowState.Minimized) return;
            window.WindowState = WindowState.Normal;
            window.Activate();
        }

        // steps

        class PhaseRow
        {
            public System.Windows.Shapes.Ellipse Ring, Dot, Disc;
            public System.Windows.Shapes.Path Tick;
            public ScaleTransform Pop, DotPop;
            public TextBlock Name, Note;
            public FrameworkElement Bar;
            public Border BarFill;
            public string DoneNote;
            public int State; // 0 wait 1 doing 2 done
        }

        static readonly Brush Waiting = new SolidColorBrush(Color.FromRgb(0x8C, 0x8C, 0x94));
        static readonly Brush Quiet = new SolidColorBrush(Color.FromRgb(0x74, 0x74, 0x7C));
        static readonly Brush Finished = new SolidColorBrush(Color.FromRgb(0xD6, 0xD6, 0xDC));
        const double BarWidth = 240;

        // name, note while waiting, note when done
        void BuildPhases(string[][] rows)
        {
            var panel = Find<StackPanel>("Phases");
            panel.Children.Clear();
            phases.Clear();
            panel.Visibility = rows.Length == 0 ? Visibility.Collapsed : Visibility.Visible;
            foreach (var spec in rows)
            {
                var row = new PhaseRow { DoneNote = spec[2] };
                var grid = new Grid { Margin = new Thickness(0, 0, 0, 14) };
                grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(30) });
                grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });

                // radio-ish mark
                var mark = new Grid
                {
                    Width = 18, Height = 18, HorizontalAlignment = HorizontalAlignment.Left, VerticalAlignment = VerticalAlignment.Top,
                    Margin = new Thickness(0, 1, 0, 0), RenderTransformOrigin = new Point(0.5, 0.5),
                };
                row.Ring = new System.Windows.Shapes.Ellipse { Stroke = Waiting, StrokeThickness = 1.5 };
                row.DotPop = new ScaleTransform(1, 1);
                row.Dot = new System.Windows.Shapes.Ellipse { Width = 8, Height = 8, Fill = Brushes.White, Opacity = 0, RenderTransformOrigin = new Point(0.5, 0.5), RenderTransform = row.DotPop };
                row.Disc = new System.Windows.Shapes.Ellipse { Fill = Brushes.White, Opacity = 0 };
                row.Tick = new System.Windows.Shapes.Path
                {
                    Data = Geometry.Parse("M5.3,9.3 L7.9,11.9 L12.8,6.5"), Stroke = new SolidColorBrush(Color.FromRgb(13, 13, 15)), StrokeThickness = 1.9,
                    StrokeStartLineCap = PenLineCap.Round, StrokeEndLineCap = PenLineCap.Round, StrokeLineJoin = PenLineJoin.Round, Opacity = 0,
                };
                row.Pop = new ScaleTransform(1, 1);
                mark.RenderTransform = row.Pop;
                mark.Children.Add(row.Ring);
                mark.Children.Add(row.Dot);
                mark.Children.Add(row.Disc);
                mark.Children.Add(row.Tick);
                grid.Children.Add(mark);

                var words = new StackPanel();
                Grid.SetColumn(words, 1);
                row.Name = new TextBlock { Text = spec[0], FontSize = 14.5, FontWeight = FontWeights.Bold, Foreground = Waiting };
                row.Note = new TextBlock { Text = spec[1], FontSize = 12.5, Foreground = Quiet, Margin = new Thickness(0, 3, 0, 0), TextTrimming = TextTrimming.CharacterEllipsis };
                // thin bar, space kept so rows dont jump
                var bar = new Grid { Width = BarWidth, Height = 3, HorizontalAlignment = HorizontalAlignment.Left, Margin = new Thickness(0, 9, 0, 0), Opacity = 0 };
                bar.Children.Add(new Border { CornerRadius = new CornerRadius(1.5), Background = new SolidColorBrush(Color.FromArgb(0x2E, 255, 255, 255)) });
                row.BarFill = new Border { CornerRadius = new CornerRadius(1.5), Background = Brushes.White, Width = 0, HorizontalAlignment = HorizontalAlignment.Left };
                bar.Children.Add(row.BarFill);
                row.Bar = bar;
                words.Children.Add(row.Name);
                words.Children.Add(row.Note);
                words.Children.Add(bar);
                grid.Children.Add(words);
                panel.Children.Add(grid);
                phases.Add(row);
            }
        }

        public void PhaseActive(int index, double fraction, string note)
        {
            if (index < 0 || index >= phases.Count) return;
            var row = phases[index];
            if (row.State == 2) return;
            if (note != null) row.Note.Text = note;
            Animate(row.BarFill, FrameworkElement.WidthProperty, BarWidth * Math.Max(0, Math.Min(1, fraction)), 300);
            if (row.State == 1) return;
            row.State = 1;
            row.Name.Foreground = Brushes.White;
            row.Note.Foreground = (Brush)shell.FindResource("Subtle");
            row.Ring.Stroke = Brushes.White;
            Animate(row.Bar, UIElement.OpacityProperty, 1, 200);
            Animate(row.Dot, UIElement.OpacityProperty, 1, 200);
            if (Motion)
            {
                row.DotPop.ScaleX = row.DotPop.ScaleY = 0.3;
                Animate(row.DotPop, ScaleTransform.ScaleXProperty, 1, 420, 0, Spring());
                Animate(row.DotPop, ScaleTransform.ScaleYProperty, 1, 420, 0, Spring());
            }
        }

        // tick
        public void PhaseDone(int index, string note)
        {
            if (index < 0 || index >= phases.Count) return;
            var row = phases[index];
            if (row.State == 2)
            {
                if (note != null) row.Note.Text = note;
                return;
            }
            row.State = 2;
            row.Note.Text = note ?? row.DoneNote;
            row.Name.Foreground = Finished;
            row.Note.Foreground = Quiet;
            Animate(row.BarFill, FrameworkElement.WidthProperty, BarWidth, 150);
            Animate(row.Bar, UIElement.OpacityProperty, 0, 250, 120);
            Animate(row.Ring, UIElement.OpacityProperty, 0, 150);
            Animate(row.Dot, UIElement.OpacityProperty, 0, 150);
            Animate(row.Disc, UIElement.OpacityProperty, 1, 180);
            Animate(row.Tick, UIElement.OpacityProperty, 1, 180, 60);
            if (Motion)
            {
                row.Pop.ScaleX = row.Pop.ScaleY = 0.6;
                Animate(row.Pop, ScaleTransform.ScaleXProperty, 1, 420, 0, Spring());
                Animate(row.Pop, ScaleTransform.ScaleYProperty, 1, 420, 0, Spring());
            }
        }

        public void ShowDone(bool removed, bool updated)
        {
            working = false;
            build.Stop();
            Restore();
            Find<TextBlock>("DoneTitle").Text = removed ? "Kiku has been removed" : updated ? "Kiku is up to date" : "Kiku is ready";
            Find<TextBlock>("DoneLine").Text = removed ? "Your music and playlists are still on this PC." : "Open it now?";
            Find<FrameworkElement>("DoneAsk").Visibility = removed || Passive ? Visibility.Collapsed : Visibility.Visible;
            Find<Button>("DoneClose").Visibility = removed && !Passive ? Visibility.Visible : Visibility.Collapsed;
            escape = Close;
            Show("Done", 1, removed ? Find<Button>("DoneClose") : Find<Button>("OpenKiku"), "");
            DrawCheck();
            if (Passive)
            {
                var timer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(1800) };
                timer.Tick += (s, e) => { timer.Stop(); Close(); };
                timer.Start();
            }
        }

        public void AskRemove(bool kikuOpen)
        {
            Ask("Remove Kiku?", "Your music, playlists and settings stay on this PC.",
                "Cancel", Close, "Remove", () => setup.Start(LaunchAction.Uninstall), null, null, true,
                kikuOpen ? "Kiku is open. It will close first." : "");
        }

        public void ShowAlready(string version)
        {
            Ask("Kiku is already here", "Version " + version + " is on this PC.",
                "Remove Kiku", () => setup.Start(LaunchAction.Uninstall), "Open Kiku", () => { setup.OpenKiku(); Close(); }, null, null, false, "");
            Find<Button>("AskLeft").Style = (Style)shell.FindResource("Destructive");
        }

        public void ShowNewer(string installed, string mine)
        {
            Ask("A newer Kiku is here", "Version " + installed + " is on this PC already, so " + mine + " has nothing to add.",
                "Close", Close, "Open Kiku", () => { setup.OpenKiku(); Close(); }, null, null, false, "");
        }

        public void ShowFailed(bool removing, string problem, int status)
        {
            working = false;
            build.Stop();
            Restore();
            string line =string.IsNullOrEmpty(problem) ? "Windows said no, with error " + (status & 0xFFFF) + "." : problem.Trim();
            Ask(removing ? "Kiku couldn't be removed" : "Kiku couldn't be installed", line,
                null, null, "Close", Close, "Show the details", setup.ShowLog, false, "");
        }

        // question page, right = enter
        void Ask(string title, string line, string left, Action onLeft, string right, Action onRight, string link, Action onLink, bool destructive, string footnote)
        {
            Find<TextBlock>("AskTitle").Text = title;
            Find<TextBlock>("AskLine").Text = line;
            var leftButton = Find<Button>("AskLeft");
            leftButton.Style = (Style)shell.FindResource("Quiet");
            leftButton.Content = left;
            leftButton.Visibility = left == null ? Visibility.Collapsed : Visibility.Visible;
            var rightButton = Find<Button>("AskRight");
            rightButton.Style = (Style)shell.FindResource(destructive ? "Destructive" : "Pill");
            rightButton.Content = right;
            var linkButton = Find<Button>("AskLink");
            linkButton.Content = link;
            linkButton.Visibility = link == null ? Visibility.Collapsed : Visibility.Visible;
            askLeft = onLeft;
            askRight = onRight;
            askLink = onLink;
            escape = Close; // never the destructive button, not today satan
            // enter = cancel on remove, no accidents
            Show("Ask", 1, destructive ? leftButton : rightButton, footnote);
        }

        public void Close()
        {
            if (closing) return;
            closing = true;
            working = false;
            shell.IsHitTestVisible = false;
            var scale = Find<ScaleTransform>("ShellScale");
            if (Motion)
            {
                Animate(scale, ScaleTransform.ScaleXProperty, 0.97, 180);
                Animate(scale, ScaleTransform.ScaleYProperty, 0.97, 180);
            }
            Animate(shell, UIElement.OpacityProperty, 0, 180, 0, new CubicEase { EasingMode = EasingMode.EaseIn }, () => window.Close());
        }

        // movement

        // page slide
        void Show(string name, int direction, Button focus, string footnote)
        {
            var next = Find<FrameworkElement>(name);
            Find<Button>("CloseButton").Visibility = name == "Working" ? Visibility.Collapsed : Visibility.Visible; // no X mid-update
            var old = page;
            page = next;
            next.Visibility = Visibility.Visible;
            next.IsHitTestVisible = true;
            if (next != old)
            {
                var slide = new TranslateTransform(Motion ? 44 * direction : 0, 0);
                next.RenderTransform = slide;
                next.Opacity = 0;
                int delay = old == null ? 120 : 70;
                Animate(next, UIElement.OpacityProperty, 1, 340, delay);
                Animate(slide, TranslateTransform.XProperty, 0, 620, delay, Settle());
                if (old != null)
                {
                    old.IsHitTestVisible = false;
                    var away = new TranslateTransform();
                    old.RenderTransform = away;
                    Animate(away, TranslateTransform.XProperty, Motion ? -30 * direction : 0, 320, 0, new CubicEase { EasingMode = EasingMode.EaseIn });
                    Animate(old, UIElement.OpacityProperty, 0, 200, 0, new CubicEase { EasingMode = EasingMode.EaseIn }, () =>
                    {
                        if (page != old) old.Visibility = Visibility.Collapsed;
                    });
                }
            }
            if (footnote != null)
            {
                var note = Find<TextBlock>("Footnote");
                note.Text = footnote;
                note.Opacity = 0;
                Animate(note, UIElement.OpacityProperty, 1, 400, 250);
            }
            focusOn = focus;
            // focus main button
            if (focus != null) window.Dispatcher.BeginInvoke(DispatcherPriority.Input, new Action(() => { if (focusOn == focus) focus.Focus(); }));
        }

        void DrawCheck()
        {
            var ring = Find<System.Windows.Shapes.Shape>("CheckRing");
            var mark = Find<System.Windows.Shapes.Shape>("CheckMark");
            var scale = Find<ScaleTransform>("CheckScale");
            ring.StrokeDashOffset = 82;
            mark.StrokeDashOffset = 12;
            mark.Opacity = 0;
            if (Motion) scale.ScaleX = scale.ScaleY = 0.7;
            Animate(scale, ScaleTransform.ScaleXProperty, 1, 700, 120, Spring());
            Animate(scale, ScaleTransform.ScaleYProperty, 1, 700, 120, Spring());
            Animate(ring, System.Windows.Shapes.Shape.StrokeDashOffsetProperty, 0, 650, 150, new CubicEase { EasingMode = EasingMode.EaseInOut });
            Animate(mark, UIElement.OpacityProperty, 1, 1, 600);
            Animate(mark, System.Windows.Shapes.Shape.StrokeDashOffsetProperty, 0, 340, 600, new CubicEase { EasingMode = EasingMode.EaseOut });
        }

        // stiff spring no bounce
        static IEasingFunction Settle() { return new ExponentialEase { Exponent = 7, EasingMode = EasingMode.EaseOut }; }

        // bouncy spring, a lil give
        static IEasingFunction Spring() { return new BackEase { Amplitude = 0.35, EasingMode = EasingMode.EaseOut }; }

        static void Animate(IAnimatable target, DependencyProperty property, double to, int ms, int delay = 0, IEasingFunction ease = null, Action done = null)
        {
            var animation = new DoubleAnimation(to, TimeSpan.FromMilliseconds(ms));
            animation.BeginTime = TimeSpan.FromMilliseconds(delay);
            animation.EasingFunction = ease ?? new CubicEase { EasingMode = EasingMode.EaseOut };
            if (done != null) animation.Completed += (s, e) => done();
            target.BeginAnimation(property, animation);
        }

        // parts

        T Find<T>(string name) where T : class { return Find<T>(shell, name); }

        internal static T Find<T>(FrameworkElement root, string name) where T : class
        {
            var found = root.FindName(name) as T;
            if (found == null) throw new InvalidOperationException("Setup.xaml has no " + typeof(T).Name + " called " + name);
            return found;
        }

        void Click(string name, Action action) { Find<Button>(name).Click += (s, e) => action(); }
    }

    // the light card, same as kiku's downloads card: logo builds itself w/ the percent, waves rise behind
    class BuildCard
    {
        readonly Border card;
        readonly System.Windows.Shapes.Path logo, waveFront, waveBack;
        readonly TranslateTransform frontMove, backMove;
        readonly TextBlock label, big, note;
        // goal = burn, shown = drawn, eased cuz burn reports in lumps
        double goal, shown, drawnAt = double.NaN;
        int shownPercent = -1;
        // apart = removing, the logo comes apart instead
        bool apart, ticking;

        public BuildCard(FrameworkElement shell)
        {
            card = Screens.Find<Border>(shell, "BuildCard");
            logo = Screens.Find<System.Windows.Shapes.Path>(shell, "LogoBuilt");
            waveFront = Screens.Find<System.Windows.Shapes.Path>(shell, "WaveFront");
            waveBack = Screens.Find<System.Windows.Shapes.Path>(shell, "WaveBack");
            frontMove = Screens.Find<TranslateTransform>(shell, "WaveFrontMove");
            backMove = Screens.Find<TranslateTransform>(shell, "WaveBackMove");
            label = Screens.Find<TextBlock>(shell, "BuildLabel");
            big = Screens.Find<TextBlock>(shell, "BuildBig");
            note = Screens.Find<TextBlock>(shell, "BuildNote");
            card.SizeChanged += (s, e) => Waves(e.NewSize);
        }

        public void Start(string label, string note, bool apart)
        {
            this.label.Text = label;
            this.note.Text = note;
            this.apart = apart;
            goal = shown = apart ? 1 : 0;
            drawnAt = double.NaN;
            shownPercent = -1;
            if (ticking) return;
            ticking = true;
            CompositionTarget.Rendering += Tick;
        }

        // 0..100 from burn, never backwards
        public void To(double percent)
        {
            double p = Math.Max(0, Math.Min(percent, 100)) / 100;
            double next = apart ? 1 - p : p;
            if (apart ? next < goal : next > goal) goal = next;
        }

        public void Stop()
        {
            if (!ticking) return;
            ticking = false;
            CompositionTarget.Rendering -= Tick;
        }

        // per frame while going
        void Tick(object sender, EventArgs e)
        {
            double h = card.ActualHeight;
            if (h <= 0) return; // not laid out yet, waves would cover everything
            shown = !Screens.Motion || Math.Abs(goal - shown) < 0.0005 ? goal : shown + (goal - shown) * 0.09;
            if (shown == drawnAt) return;
            drawnAt = shown;
            logo.Data = LogoAt(shown);
            frontMove.Y = h * (1 - shown);
            backMove.Y = h * (1 - shown) - 7;
            int percent = (int)Math.Round((apart ? 1 - shown : shown) * 100);
            if (percent == shownPercent) return;
            shownPercent = percent;
            big.Text = percent + "%";
        }

        // waves + drift
        void Waves(Size size)
        {
            card.Clip = new RectangleGeometry(new Rect(size), 11, 11); // rounded corners, border alone doesnt clip shit
            waveFront.Data = Wave(size.Width, size.Height, 6, 0);
            waveBack.Data = Wave(size.Width, size.Height, 8, 2.2);
            drawnAt = double.NaN;
            if (!Screens.Motion) return;
            frontMove.BeginAnimation(TranslateTransform.XProperty, new DoubleAnimation(0, -size.Width, TimeSpan.FromMilliseconds(3600)) { RepeatBehavior = RepeatBehavior.Forever });
            backMove.BeginAnimation(TranslateTransform.XProperty, new DoubleAnimation(-size.Width, 0, TimeSpan.FromMilliseconds(5200)) { RepeatBehavior = RepeatBehavior.Forever });
        }

        // 2 widths of sine so sliding one width loops clean
        static Geometry Wave(double width, double height, double amplitude, double phase)
        {
            var edge = new PolyLineSegment();
            for (int i = 1; i <= 96; i++)
            {
                double x = width * 2 * i / 96;
                edge.Points.Add(new Point(x, amplitude * Math.Sin(x / width * 2 * Math.PI + phase)));
            }
            edge.Points.Add(new Point(width * 2, height + amplitude));
            edge.Points.Add(new Point(0, height + amplitude));
            var shape = new PathGeometry(new[] { new PathFigure(new Point(0, amplitude * Math.Sin(phase)), new PathSegment[] { edge }, true) });
            shape.Freeze();
            return shape;
        }

        // logo bars, same as LogoMark in the app: x0 y0 x1 y1, 52 wide
        static readonly double[][] Bars =
        {
            new double[] { 512, 202, 512, 822 },
            new double[] { 392, 307, 392, 468 }, new double[] { 392, 556, 392, 717 },
            new double[] { 632, 307, 632, 468 }, new double[] { 632, 556, 632, 717 },
            new double[] { 316, 512, 468, 512 }, new double[] { 556, 512, 708, 512 },
            new double[] { 272, 387, 272, 637 }, new double[] { 752, 387, 752, 637 },
        };

        // logo at x% built, middle first like LogoMark. 1 = whole thing
        internal static Geometry LogoAt(double progress)
        {
            var group = new GeometryGroup();
            foreach (var b in Bars)
            {
                double ox = Math.Max(Math.Min(b[0], b[2]), Math.Min(512, Math.Max(b[0], b[2])));
                double oy = Math.Max(Math.Min(b[1], b[3]), Math.Min(512, Math.Max(b[1], b[3])));
                double start = Math.Sqrt((ox - 512) * (ox - 512) + (oy - 512) * (oy - 512)) / 240 * 0.4;
                double drawn = Math.Max(0, Math.Min(1, (progress - start) / 0.6));
                if (drawn <= 0) continue;
                double x0 = ox + (b[0] - ox) * drawn, y0 = oy + (b[1] - oy) * drawn;
                double x1 = ox + (b[2] - ox) * drawn, y1 = oy + (b[3] - oy) * drawn;
                group.Children.Add(new RectangleGeometry(b[0] == b[2] ? new Rect(x0 - 26, y0, 52, y1 - y0) : new Rect(x0, y0 - 26, x1 - x0, 52)));
            }
            group.Freeze();
            return group;
        }
    }

    // folder picker
    static class Picker
    {
        public static string PickFolder(IntPtr owner, string start)
        {
            try
            {
                var dialog = (IFileDialog)new FileOpenDialog();
                dialog.SetOptions(0x20 | 0x40 | 0x800); // pick folders flags
                dialog.SetTitle("Choose where Kiku goes");
                string existing = start;
                while (!string.IsNullOrEmpty(existing) && !Directory.Exists(existing)) existing = Path.GetDirectoryName(existing);
                IShellItem folder;
                if (!string.IsNullOrEmpty(existing) && SHCreateItemFromParsingName(existing, IntPtr.Zero, typeof(IShellItem).GUID, out folder) == 0) dialog.SetFolder(folder);
                if (dialog.Show(owner) != 0) return null; // cancelled
                IShellItem result;
                dialog.GetResult(out result);
                string path;
                result.GetDisplayName(0x80058000, out path); // SIGDN_FILESYSPATH
                return path;
            }
            catch (Exception) { return null; }
        }

        [DllImport("shell32.dll", CharSet = CharSet.Unicode, PreserveSig = true)]
        static extern int SHCreateItemFromParsingName(string path, IntPtr context, [MarshalAs(UnmanagedType.LPStruct)] Guid riid, out IShellItem item);

        [ComImport, Guid("DC1C5A9C-E88A-4dde-A5A1-60F82A20AEF7")]
        class FileOpenDialog { }

        // only the slots we use, the rest are placeholders
        [ComImport, Guid("42f85136-db7e-439c-85f1-e4075d135fc8"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
        interface IFileDialog
        {
            [PreserveSig] int Show(IntPtr parent);
            void SetFileTypes();
            void SetFileTypeIndex();
            void GetFileTypeIndex();
            void Advise();
            void Unadvise();
            void SetOptions(uint options);
            void GetOptions();
            void SetDefaultFolder(IShellItem item);
            void SetFolder(IShellItem item);
            void GetFolder();
            void GetCurrentSelection();
            void SetFileName();
            void GetFileName();
            void SetTitle([MarshalAs(UnmanagedType.LPWStr)] string title);
            void SetOkButtonLabel();
            void SetFileNameLabel();
            void GetResult(out IShellItem item);
        }

        [ComImport, Guid("43826d1e-e718-42ee-bc55-a1e261c37bfe"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
        interface IShellItem
        {
            void BindToHandler();
            void GetParent();
            void GetDisplayName(uint form, [MarshalAs(UnmanagedType.LPWStr)] out string name);
        }
    }
}
