using System.ComponentModel;
using System.Diagnostics;

namespace AynThorManager.Desktop.ViewModels;

internal static class UrlLauncher
{
    public static void Open(string url)
    {
        try
        {
            Process.Start(new ProcessStartInfo { FileName = url, UseShellExecute = true });
        }
        catch (Exception ex) when (ex is Win32Exception or InvalidOperationException)
        {
        }
    }
}
