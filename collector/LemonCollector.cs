using System;
using System.Diagnostics;
using System.IO;
using System.Net;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;

namespace Lemon.Collector
{
    class Program
    {
        [DllImport("user32.dll")]
        private static extern IntPtr GetForegroundWindow();

        [DllImport("user32.dll", SetLastError = true, CharSet = CharSet.Auto)]
        private static extern int GetWindowText(IntPtr hWnd, StringBuilder lpString, int nMaxCount);

        [DllImport("user32.dll", SetLastError = true)]
        private static extern uint GetWindowThreadProcessId(IntPtr hWnd, out uint lpdwProcessId);

        [StructLayout(LayoutKind.Sequential)]
        struct LASTINPUTINFO
        {
            public static readonly int SizeOf = Marshal.SizeOf(typeof(LASTINPUTINFO));
            [MarshalAs(UnmanagedType.U4)]
            public int cbSize;
            [MarshalAs(UnmanagedType.U4)]
            public uint dwTime;
        }

        [DllImport("user32.dll")]
        static extern bool GetLastInputInfo(ref LASTINPUTINFO plii);

        private const string API_URL = "http://127.0.0.6:10000/api/v1/activity/ingest";

        private static string lastProcessName = "";
        private static string lastWindowTitle = "";
        private static bool wasIdle = false;

        static void Main(string[] args)
        {
            Console.WriteLine("==================================================");
            Console.WriteLine("Lemon Windows Native Activity Collector");
            Console.WriteLine("Monitoring foreground focus, window titles, and idle state...");
            Console.WriteLine("Target API: " + API_URL);
            Console.WriteLine("==================================================");

            while (true)
            {
                try
                {
                    CheckIdleState();
                    CheckForegroundWindow();
                }
                catch (Exception ex)
                {
                    Console.WriteLine("Collector exception: " + ex.Message);
                }

                Thread.Sleep(1000);
            }
        }

        private static void CheckIdleState()
        {
            LASTINPUTINFO lastInput = new LASTINPUTINFO();
            lastInput.cbSize = LASTINPUTINFO.SizeOf;
            if (GetLastInputInfo(ref lastInput))
            {
                uint envTicks = (uint)Environment.TickCount;
                uint idleMilliseconds = unchecked(envTicks - lastInput.dwTime);

                // Threshold: 3 minutes = 180,000 ms
                bool isIdleNow = idleMilliseconds >= 180000;

                if (isIdleNow && !wasIdle)
                {
                    wasIdle = true;
                    SendEvent("IDLE_START", "System", "system.exe", "User Idle", "Desktop 1");
                }
                else if (!isIdleNow && wasIdle)
                {
                    wasIdle = false;
                    SendEvent("IDLE_END", "System", "system.exe", "User Active", "Desktop 1");
                }
            }
        }

        private static void CheckForegroundWindow()
        {
            IntPtr hwnd = GetForegroundWindow();
            if (hwnd == IntPtr.Zero) return;

            // Get Window Title
            StringBuilder titleBuilder = new StringBuilder(1024);
            GetWindowText(hwnd, titleBuilder, 1024);
            string windowTitle = titleBuilder.ToString();

            // Get Process ID
            uint processId;
            GetWindowThreadProcessId(hwnd, out processId);
            if (processId == 0) return;

            string processName = "Unknown";
            try
            {
                Process proc = Process.GetProcessById((int)processId);
                processName = proc.ProcessName + ".exe";
            }
            catch { }

            // Deduplicate unchanged observation
            if (processName == lastProcessName && windowTitle == lastWindowTitle)
            {
                return;
            }

            lastProcessName = processName;
            lastWindowTitle = windowTitle;

            string appName = CleanAppName(processName, windowTitle);
            Console.WriteLine(string.Format("[{0:HH:mm:ss}] Focused: {1} | {2}", DateTime.Now, appName, windowTitle));

            SendEvent("APP_FOREGROUND", appName, processName, windowTitle, "Desktop 1");
        }

        private static string CleanAppName(string processName, string windowTitle)
        {
            string lowerProc = processName.ToLowerInvariant();
            if (lowerProc.Contains("chrome")) return "Google Chrome";
            if (lowerProc.Contains("msedge")) return "Microsoft Edge";
            if (lowerProc.Contains("code")) return "Visual Studio Code";
            if (lowerProc.Contains("cursor")) return "Cursor IDE";
            if (lowerProc.Contains("antigravity")) return "Antigravity IDE";
            if (lowerProc.Contains("windowsterminal")) return "Windows Terminal";
            if (lowerProc.Contains("explorer")) return "File Explorer";
            if (lowerProc.Contains("spotify")) return "Spotify";
            if (lowerProc.Contains("slack")) return "Slack";
            if (lowerProc.Contains("discord")) return "Discord";
            if (lowerProc.Contains("mongodbcompass")) return "MongoDB Compass";
            if (lowerProc.Contains("mongod")) return "MongoDB Compass";
            if (lowerProc.Contains("notepad")) return "Notepad";
            if (lowerProc.Contains("snippingtool")) return "Snipping Tool";

            return processName.Replace(".exe", "");
        }

        private static void SendEvent(string eventType, string appName, string processName, string windowTitle, string virtualDesktop)
        {
            double nowUtc = (DateTime.UtcNow - new DateTime(1970, 1, 1, 0, 0, 0, DateTimeKind.Utc)).TotalSeconds;
            
            // Safe JSON formatting
            string safeTitle = (windowTitle ?? "").Replace("\\", "\\\\").Replace("\"", "\\\"").Replace("\r", "").Replace("\n", " ");
            string safeApp = (appName ?? "").Replace("\\", "\\\\").Replace("\"", "\\\"");
            string safeProc = (processName ?? "").Replace("\\", "\\\\").Replace("\"", "\\\"");

            string json = string.Format(
                "{{\"event_type\":\"{0}\",\"timestamp_utc\":{1},\"app_name\":\"{2}\",\"process_name\":\"{3}\",\"window_title\":\"{4}\",\"virtual_desktop\":\"{5}\",\"collector\":\"native-csharp\"}}",
                eventType, nowUtc.ToString("F3", System.Globalization.CultureInfo.InvariantCulture), safeApp, safeProc, safeTitle, virtualDesktop ?? "Desktop 1"
            );

            ThreadPool.QueueUserWorkItem(delegate
            {
                try
                {
                    HttpWebRequest request = (HttpWebRequest)WebRequest.Create(API_URL);
                    request.Method = "POST";
                    request.ContentType = "application/json";
                    request.Timeout = 2000;

                    byte[] data = Encoding.UTF8.GetBytes(json);
                    request.ContentLength = data.Length;

                    using (Stream stream = request.GetRequestStream())
                    {
                        stream.Write(data, 0, data.Length);
                    }

                    using (HttpWebResponse response = (HttpWebResponse)request.GetResponse())
                    {
                        // Discard response
                    }
                }
                catch { }
            });
        }
    }
}
