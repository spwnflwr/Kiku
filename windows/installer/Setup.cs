// Kiku's installer screens. Burn (WiX's bootstrapper) installs Kiku's MSI; this is the window around it, with pages that
// slide and fade like a Mac installer's. The packageInstaller task in windows/build.gradle.kts compiles it with the C#
// compiler that comes with Windows, so it's written in that compiler's C# 5. Setup.xaml is the look.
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
    /// <summary>Talks to Burn: finds what's installed, then installs, updates or removes Kiku.</summary>
    public class KikuSetup : BootstrapperApplication
    {
        Dispatcher ui;
        Screens screens;
        string version = "";
        string otherVersion = "";
        bool present, older, newer;
        string folder;
        /// <summary>Where Windows says a Kiku is installed now, if one is.</summary>
        string installedAt;
        LaunchAction running;
        volatile bool cancelling;
        int lastPercent = -1;
        string problem;
        int exitCode;
        /// <summary>The step installing is on: 0 fetching, 1 verifying, 2 extracting.</summary>
        int step = -1;
        int lastStepPercent = -1;
        /// <summary>Set when the copy of Kiku inside this installer isn't the one it was built with.</summary>
        volatile bool damaged;

        /// <summary>The bundle's own default (InstallFolder in bundle.wxs), usually AppData\Local\Kiku.</summary>
        internal string UsualFolder { get; private set; }

        protected override void Run()
        {
            SetProcessDPIAware(); // sharp on high-resolution screens, instead of stretched
            ui = Dispatcher.CurrentDispatcher;
            version = Short(Engine.VersionVariables["WixBundleVersion"]);
            DetectBegin += (s, e) => { if (e.Installed) present = true; };
            DetectRelatedBundle += (s, e) => Related(e.Operation, e.Version);
            DetectRelatedMsiPackage += (s, e) => Related(e.Operation, e.Version);
            DetectPackageComplete += (s, e) => { if (e.PackageId == "Kiku" && e.State == PackageState.Present) present = true; };
            DetectComplete += (s, e) => OnUi(() => Detected(e.Status));
            PlanComplete += (s, e) =>
            {
                if (e.Status >= 0 && !cancelling) Engine.Apply(screens == null ? IntPtr.Zero : screens.Handle);
                else OnUi(() => Finished(cancelling ? Cancelled : e.Status));
            };
            // Installing goes in three steps, each with its share of the bar: fetching Kiku out of this installer (a quarter),
            // checking its SHA-256 (a tenth), then Windows Installer extracting it into its folder (the rest).
            CacheAcquireProgress += (s, e) =>
            {
                Report(e.OverallPercentage * 0.25);
                Step(0, e.OverallPercentage);
                e.Result = cancelling ? Result.Cancel : Result.Ok;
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
                    Step(2, e.OverallPercentage);
                }
                e.Result = cancelling ? Result.Cancel : Result.Ok;
            };
            Error += (s, e) => { if (!string.IsNullOrEmpty(e.ErrorMessage)) problem = e.ErrorMessage; };
            ApplyComplete += (s, e) => OnUi(() => Finished(e.Status));

            UsualFolder = Engine.FormatString(Engine.StringVariables["InstallFolder"]).TrimEnd('\\');
            folder = UsualFolder;
            // A folder can be given on the command line: Kiku-1.6.0.exe /quiet InstallFolder=D:\Apps\Kiku. Burn 3 leaves
            // Name=Value arguments to the installer's own code, so this is where it's read.
            foreach (string arg in Command.GetCommandLineArgs())
            {
                if (!arg.StartsWith("InstallFolder=", StringComparison.OrdinalIgnoreCase)) continue;
                string asked = arg.Substring("InstallFolder=".Length).Trim('"').TrimEnd('\\');
                if (Path.IsPathRooted(asked)) folder = asked;
            }
            // A Kiku that's already installed stays where it is: updates go there, and removing it removes it from there.
            installedAt = InstalledFolder(Engine.StringVariables["KikuUpgradeCode"]);
            if (installedAt != null) folder = installedAt;
            if (Command.Display == Display.Full || Command.Display == Display.Passive) screens = new Screens(this, Command.Display == Display.Passive);
            Engine.Detect();
            Dispatcher.Run();
            Engine.Quit(exitCode);
        }

        const int Cancelled = unchecked((int)0x80070642); // ERROR_INSTALL_USEREXIT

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
                if (newer && !removing) { exitCode = 1638; Leave(); } // ERROR_PRODUCT_VERSION: a newer Kiku is already here
                else Start(removing ? LaunchAction.Uninstall : LaunchAction.Install);
                return;
            }
            if (removing) screens.AskRemove(KikuIsOpen());
            else if (newer) screens.ShowNewer(otherVersion, version);
            else if (present) screens.ShowAlready(version);
            else screens.ShowWelcome(older, otherVersion, version, KikuIsOpen());
        }

        // ----- What the screens ask for -----

        internal string Folder
        {
            get { return folder; }
            set { folder = value; }
        }

        internal void Start(LaunchAction action)
        {
            running = action;
            cancelling = false;
            damaged = false;
            problem = null;
            lastPercent = -1;
            step = -1;
            lastStepPercent = -1;
            // Windows Installer removes files from whatever folder it's told, so removing only ever names the real one, or
            // none, and then it works that out itself.
            Engine.StringVariables["InstallFolder"] = action == LaunchAction.Uninstall ? installedAt ?? "" : folder;
            if (screens != null) screens.ShowWorking(action == LaunchAction.Uninstall, older);
            var thread = new Thread(() =>
            {
                QuitKiku(folder); // it can't be replaced while it runs, even hidden in the tray
                OnUi(() => Engine.Plan(action)); // from the screens' thread, as WiX's own installer calls it
            });
            thread.IsBackground = true;
            thread.Start();
        }

        internal void Cancel() { cancelling = true; }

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
            catch (Exception) { } // nothing to do about it from here, and the Start menu has Kiku too
        }

        internal void ShowLog()
        {
            try { Process.Start(Engine.StringVariables["WixBundleLog"]); }
            catch (Exception) { }
        }

        internal bool KikuIsOpen() { return KikusIn(folder).Length > 0; }

        // ----- Progress and the end -----

        void Report(double percent)
        {
            int whole = (int)percent;
            if (screens == null || whole == lastPercent) return;
            lastPercent = whole;
            OnUi(() => screens.Progress(percent));
        }

        void Finished(int status)
        {
            exitCode = status >= 0 ? 0 : status & 0xFFFF; // the Windows error inside Burn's HRESULT
            if (screens == null) { Leave(); return; }
            bool removing = running == LaunchAction.Uninstall;
            if (status >= 0 && !removing)
            {
                // The last step ticks off, and stays in view a moment before the end.
                screens.PhaseDone(2, null);
                var pause = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(650) };
                pause.Tick += (s, e) => { pause.Stop(); screens.ShowDone(false, older); };
                pause.Start();
            }
            else if (status >= 0) screens.ShowDone(true, older);
            else if (damaged) screens.ShowFailed(false, "This copy of the installer doesn't match its SHA-256 fingerprint, so nothing was installed. Download Kiku again.", status);
            else if (cancelling || status == Cancelled) screens.Close(); // nothing was changed
            else screens.ShowFailed(removing, problem, status);
        }

        /// <summary>
        /// Moves the steps on to [index] (ticking off the ones before) and shows how far it's got. From Burn's threads.
        /// </summary>
        void Step(int index, double percent)
        {
            if (screens == null || running == LaunchAction.Uninstall) return;
            int whole = (int)percent;
            if (index == step && whole == lastStepPercent) return;
            bool moved = index > step;
            int from = step;
            if (index >= step) { step = index; lastStepPercent = whole; } else return; // Burn's phases overlap; never backwards
            OnUi(() =>
            {
                if (moved) for (int i = Math.Max(from, 0); i < index; i++) screens.PhaseDone(i, null);
                screens.PhaseActive(index, whole + "%");
            });
        }

        /// <summary>
        /// Checks the copy of Kiku's MSI that Burn has just taken out of this installer against the SHA-256 it was built
        /// with (KikuMsiSha256, from windows/build.gradle.kts), before Windows Installer runs it.
        /// </summary>
        Result Verify()
        {
            Step(1, 0);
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
                Done(1, "skipped");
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
                        if (cancelling) return Result.Cancel;
                        sha.TransformBlock(buffer, 0, n, null, 0);
                        read += n;
                        double percent = read * 100.0 / total;
                        Report(25 + percent * 0.1);
                        Step(1, percent);
                    }
                    sha.TransformFinalBlock(buffer, 0, 0);
                    string actual = BitConverter.ToString(sha.Hash).Replace("-", "").ToLowerInvariant();
                    Engine.Log(LogLevel.Standard, "Kiku: SHA-256 of " + msi + " is " + actual + ", built as " + expected.ToLowerInvariant());
                    if (actual != expected.ToLowerInvariant())
                    {
                        damaged = true;
                        return Result.Cancel;
                    }
                    Done(1, actual.Substring(0, 8));
                }
            }
            catch (IOException ex)
            {
                Engine.Log(LogLevel.Standard, "Kiku: couldn't read " + msi + " to check its SHA-256: " + ex.Message);
                Done(1, "skipped");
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

        // ----- Windows -----

        /// <summary>Asks Kiku to quit (1.6 and later listen for this), and ends it if it doesn't.</summary>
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

        /// <summary>Kiku.exe running from this folder. Others, and this installer whatever it's called, are left alone.</summary>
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
            IntPtr handle = OpenProcess(0x1000, false, process.Id); // PROCESS_QUERY_LIMITED_INFORMATION, enough across 32 and 64 bits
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

    /// <summary>The window: one card whose pages slide and fade into each other.</summary>
    public class Screens
    {
        readonly KikuSetup setup;
        readonly Window window;
        readonly FrameworkElement shell;
        FrameworkElement page;
        Button focusOn;
        Action escape, askLeft, askRight, askLink;
        bool working, closing;
        double filled;
        /// <summary>The steps shown while installing, each a row: its mark, its name, and a note on the right.</summary>
        readonly System.Collections.Generic.List<PhaseRow> phases = new System.Collections.Generic.List<PhaseRow>();
        // Moves along the bar's stripes, so the bar keeps visibly working between Burn's reports.
        readonly TranslateTransform stripesMoving = new TranslateTransform();
        /// <summary>Burn wants the window's handle from its own thread, so it's kept here once the window exists.</summary>
        public IntPtr Handle;
        public readonly bool Passive;
        // Off when Windows is set to show fewer animations: pages then fade without sliding, as on a Mac with Reduce Motion.
        static readonly bool Motion = SystemParameters.ClientAreaAnimation;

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
            Click("Stop", RequestCancel);
            Click("NotNow", Close);
            Click("OpenKiku", () => { setup.OpenKiku(); Close(); });
            Click("DoneClose", Close);
            Click("AskLeft", () => askLeft());
            Click("AskRight", () => askRight());
            Click("AskLink", () => askLink());
            Click("CloseButton", () => escape());

            window.SourceInitialized += (s, e) => Handle = new WindowInteropHelper(window).Handle;
            window.MouseLeftButtonDown += (s, e) => { if (e.ButtonState == MouseButtonState.Pressed) window.DragMove(); };
            window.KeyDown += (s, e) => { if (e.Key == Key.Escape) { e.Handled = true; escape(); } };
            window.Closing += (s, e) => { if (working) { e.Cancel = true; RequestCancel(); } };
            window.Closed += (s, e) => setup.Leave();
            escape = Close;

            window.Show();
            Animate(shell, UIElement.OpacityProperty, 1, 320);
            var scale = Find<ScaleTransform>("ShellScale");
            if (!Motion) scale.ScaleX = scale.ScaleY = 1;
            Animate(scale, ScaleTransform.ScaleXProperty, 1, 520, 0, Spring());
            Animate(scale, ScaleTransform.ScaleYProperty, 1, 520, 0, Spring());
        }

        // ----- Pages -----

        public void ShowWelcome(bool update, string from, string to, bool kikuOpen)
        {
            Find<TextBlock>("WelcomeLine").Text = update
                ? "Kiku " + to + " is here. Your music and playlists stay as they are."
                : "A music player for the music you own.";
            var install = Find<Button>("Install");
            install.Content = update ? "Update" : "Install";
            // An update goes where the old Kiku already is.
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
                Find<TextBox>("FolderPath").Text = setup.Folder; // not a folder Windows can use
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
            // Like on a Mac, the place chosen gets a Kiku folder inside it, so nothing else ends up mixed with Kiku.
            if (!string.Equals(Path.GetFileName(picked.TrimEnd('\\')), "Kiku", StringComparison.OrdinalIgnoreCase)) picked = Path.Combine(picked, "Kiku");
            Find<TextBox>("FolderPath").Text = picked;
        }

        public void ShowWorking(bool removing, bool update)
        {
            working = true;
            Find<TextBlock>("WorkingTitle").Text = removing ? "Removing Kiku" : update ? "Updating Kiku" : "Installing Kiku";
            Find<TextBlock>("WorkingLine").Text = "This only takes a moment.";
            var stop = Find<Button>("Stop");
            stop.IsEnabled = true;
            stop.Visibility = Passive ? Visibility.Collapsed : Visibility.Visible;
            filled = 0;
            var fill = Find<Border>("Fill");
            fill.BeginAnimation(FrameworkElement.WidthProperty, null);
            fill.Width = 0;
            fill.Background = Stripes();
            BuildPhases(removing ? new string[0] : new[] { "Fetching", "Verifying SHA-256", "Extracting" });
            if (!removing) PhaseActive(0, "");
            escape = RequestCancel;
            Show("Working", 1, null, "");
            if (Motion)
            {
                // The icon breathes slowly while Kiku goes in.
                var breath = new DoubleAnimation(1, 1.045, TimeSpan.FromMilliseconds(1300));
                breath.AutoReverse = true;
                breath.RepeatBehavior = RepeatBehavior.Forever;
                breath.EasingFunction = new SineEase { EasingMode = EasingMode.EaseInOut };
                Find<ScaleTransform>("Breath").BeginAnimation(ScaleTransform.ScaleXProperty, breath);
                Find<ScaleTransform>("Breath").BeginAnimation(ScaleTransform.ScaleYProperty, breath);
            }
        }

        public void Progress(double percent)
        {
            if (!working || percent <= filled) return; // never backwards, even when Burn's phases overlap
            filled = Math.Min(percent, 100);
            Animate(Find<Border>("Fill"), FrameworkElement.WidthProperty, 252 * filled / 100, 450);
        }

        // ----- The steps -----

        class PhaseRow
        {
            public Grid Mark;
            public System.Windows.Shapes.Ellipse Ring, Spinner, Dot;
            public System.Windows.Shapes.Path Tick;
            public ScaleTransform Pop;
            public TextBlock Name, Note;
            public int State; // 0 waiting, 1 under way, 2 done
        }

        void BuildPhases(string[] names)
        {
            var panel = Find<StackPanel>("Phases");
            panel.Children.Clear();
            phases.Clear();
            panel.Visibility = names.Length == 0 ? Visibility.Collapsed : Visibility.Visible;
            foreach (string name in names)
            {
                var row = new PhaseRow();
                var grid = new Grid { Height = 28 };
                grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(28) });
                grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
                grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

                row.Mark = new Grid { Width = 16, Height = 16, HorizontalAlignment = HorizontalAlignment.Left, RenderTransformOrigin = new Point(0.5, 0.5) };
                row.Ring = new System.Windows.Shapes.Ellipse { Stroke = new SolidColorBrush(Color.FromArgb(0x55, 255, 255, 255)), StrokeThickness = 1.5 };
                // A short arc going round while the step is under way.
                row.Spinner = new System.Windows.Shapes.Ellipse
                {
                    Stroke = Brushes.White, StrokeThickness = 2, StrokeDashArray = new DoubleCollection { 7, 20 },
                    StrokeDashCap = PenLineCap.Round, Opacity = 0, RenderTransformOrigin = new Point(0.5, 0.5), RenderTransform = new RotateTransform(),
                };
                row.Dot = new System.Windows.Shapes.Ellipse { Fill = Brushes.White, Opacity = 0 };
                row.Tick = new System.Windows.Shapes.Path
                {
                    Data = Geometry.Parse("M4.6,8.4 L7.0,10.8 L11.6,5.6"), Stroke = new SolidColorBrush(Color.FromRgb(13, 13, 15)), StrokeThickness = 1.8,
                    StrokeStartLineCap = PenLineCap.Round, StrokeEndLineCap = PenLineCap.Round, StrokeLineJoin = PenLineJoin.Round, Opacity = 0,
                };
                row.Pop = new ScaleTransform(1, 1);
                row.Mark.RenderTransform = row.Pop;
                row.Mark.Children.Add(row.Ring);
                row.Mark.Children.Add(row.Spinner);
                row.Mark.Children.Add(row.Dot);
                row.Mark.Children.Add(row.Tick);
                Grid.SetColumn(row.Mark, 0);
                row.Mark.VerticalAlignment = VerticalAlignment.Center;

                row.Name = new TextBlock { Text = name, FontSize = 13.5, Foreground = new SolidColorBrush(Color.FromArgb(0x70, 255, 255, 255)), VerticalAlignment = VerticalAlignment.Center };
                Grid.SetColumn(row.Name, 1);
                row.Note = new TextBlock
                {
                    FontSize = 12, Foreground = (Brush)shell.FindResource("Subtle"), VerticalAlignment = VerticalAlignment.Center,
                    FontFamily = new FontFamily("Cascadia Mono, Consolas"),
                };
                Grid.SetColumn(row.Note, 2);
                grid.Children.Add(row.Mark);
                grid.Children.Add(row.Name);
                grid.Children.Add(row.Note);
                panel.Children.Add(grid);
                phases.Add(row);
            }
        }

        public void PhaseActive(int index, string note)
        {
            if (index < 0 || index >= phases.Count) return;
            var row = phases[index];
            row.Note.Text = note;
            if (row.State != 0) return;
            row.State = 1;
            row.Name.Foreground = Brushes.White;
            Animate(row.Ring, UIElement.OpacityProperty, 0.35, 200);
            Animate(row.Spinner, UIElement.OpacityProperty, 1, 200);
            if (Motion)
            {
                var spin = new DoubleAnimation(0, 360, TimeSpan.FromMilliseconds(900)) { RepeatBehavior = RepeatBehavior.Forever };
                ((RotateTransform)row.Spinner.RenderTransform).BeginAnimation(RotateTransform.AngleProperty, spin);
            }
        }

        /// <summary>Ticks a step off: the arc gives way to a white disc with a tick that pops in. [note] stays on the right.</summary>
        public void PhaseDone(int index, string note)
        {
            if (index < 0 || index >= phases.Count) return;
            var row = phases[index];
            if (note != null) row.Note.Text = note;
            else if (row.State != 2) row.Note.Text = "";
            if (row.State == 2) return;
            row.State = 2;
            row.Name.Foreground = (Brush)shell.FindResource("Subtle");
            ((RotateTransform)row.Spinner.RenderTransform).BeginAnimation(RotateTransform.AngleProperty, null);
            Animate(row.Spinner, UIElement.OpacityProperty, 0, 150);
            Animate(row.Ring, UIElement.OpacityProperty, 0, 150);
            Animate(row.Dot, UIElement.OpacityProperty, 1, 180);
            Animate(row.Tick, UIElement.OpacityProperty, 1, 180, 60);
            if (Motion)
            {
                row.Pop.ScaleX = row.Pop.ScaleY = 0.6;
                Animate(row.Pop, ScaleTransform.ScaleXProperty, 1, 420, 0, Spring());
                Animate(row.Pop, ScaleTransform.ScaleYProperty, 1, 420, 0, Spring());
            }
        }

        /// <summary>White, crossed by soft diagonal bands that run along the bar for as long as it works.</summary>
        Brush Stripes()
        {
            var bands = new LinearGradientBrush
            {
                StartPoint = new Point(0, 0), EndPoint = new Point(8, 8), MappingMode = BrushMappingMode.Absolute, SpreadMethod = GradientSpreadMethod.Repeat,
            };
            bands.GradientStops.Add(new GradientStop(Colors.White, 0));
            bands.GradientStops.Add(new GradientStop(Colors.White, 0.5));
            bands.GradientStops.Add(new GradientStop(Color.FromRgb(0xB9, 0xB9, 0xC2), 0.5));
            bands.GradientStops.Add(new GradientStop(Color.FromRgb(0xB9, 0xB9, 0xC2), 1));
            bands.Transform = stripesMoving;
            // One whole band along: 16 across, for bands 8 apart at 45 degrees, so the loop has no seam.
            if (Motion) stripesMoving.BeginAnimation(TranslateTransform.XProperty, new DoubleAnimation(0, 16, TimeSpan.FromMilliseconds(600)) { RepeatBehavior = RepeatBehavior.Forever });
            return bands;
        }

        public void ShowDone(bool removed, bool updated)
        {
            working = false;
            stripesMoving.BeginAnimation(TranslateTransform.XProperty, null);
            StopBreathing();
            Animate(Find<Border>("Fill"), FrameworkElement.WidthProperty, 252, 250);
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
            stripesMoving.BeginAnimation(TranslateTransform.XProperty, null);
            StopBreathing();
            string line = string.IsNullOrEmpty(problem) ? "Windows said no, with error " + (status & 0xFFFF) + "." : problem.Trim();
            Ask(removing ? "Kiku couldn't be removed" : "Kiku couldn't be installed", line,
                null, null, "Close", Close, "Show the details", setup.ShowLog, false, "");
        }

        /// <summary>The question page, with up to two buttons and a link. The right-hand button is the one Enter presses.</summary>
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
            escape = Close; // never the destructive button
            // Removing is offered, never pressed for you: Enter goes to Cancel on that page.
            Show("Ask", 1, destructive ? leftButton : rightButton, footnote);
        }

        void RequestCancel()
        {
            if (!working) return;
            setup.Cancel();
            Find<Button>("Stop").IsEnabled = false;
            Find<TextBlock>("WorkingLine").Text = "Stopping, and putting things back as they were…";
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

        // ----- Movement -----

        /// <summary>
        /// The new page comes in from the side it's going towards and settles, the old one drifts the other way and fades.
        /// Interrupting a change mid-way carries on from wherever things are.
        /// </summary>
        void Show(string name, int direction, Button focus, string footnote)
        {
            var next = Find<FrameworkElement>(name);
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
            // Focus moves once the page is in, so Enter presses the main button and Tab starts from it.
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

        void StopBreathing()
        {
            var breath = Find<ScaleTransform>("Breath");
            Animate(breath, ScaleTransform.ScaleXProperty, 1, 300);
            Animate(breath, ScaleTransform.ScaleYProperty, 1, 300);
        }

        /// <summary>Settles quickly with no bounce, like a stiff, well-damped spring.</summary>
        static IEasingFunction Settle() { return new ExponentialEase { Exponent = 7, EasingMode = EasingMode.EaseOut }; }

        /// <summary>A slight overshoot and back, like a spring with a little give.</summary>
        static IEasingFunction Spring() { return new BackEase { Amplitude = 0.35, EasingMode = EasingMode.EaseOut }; }

        static void Animate(IAnimatable target, DependencyProperty property, double to, int ms, int delay = 0, IEasingFunction ease = null, Action done = null)
        {
            var animation = new DoubleAnimation(to, TimeSpan.FromMilliseconds(ms));
            animation.BeginTime = TimeSpan.FromMilliseconds(delay);
            animation.EasingFunction = ease ?? new CubicEase { EasingMode = EasingMode.EaseOut };
            if (done != null) animation.Completed += (s, e) => done();
            target.BeginAnimation(property, animation);
        }

        // ----- Parts -----

        T Find<T>(string name) where T : class
        {
            var found = shell.FindName(name) as T;
            if (found == null) throw new InvalidOperationException("Setup.xaml has no " + typeof(T).Name + " called " + name);
            return found;
        }

        void Click(string name, Action action) { Find<Button>(name).Click += (s, e) => action(); }
    }

    /// <summary>Windows' own folder picker, the one Explorer and Kiku use.</summary>
    static class Picker
    {
        public static string PickFolder(IntPtr owner, string start)
        {
            try
            {
                var dialog = (IFileDialog)new FileOpenDialog();
                dialog.SetOptions(0x20 | 0x40 | 0x800); // FOS_PICKFOLDERS | FOS_FORCEFILESYSTEM | FOS_PATHMUSTEXIST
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

        // Only the calls used here are spelt out; the others hold their places in the interface's order.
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
