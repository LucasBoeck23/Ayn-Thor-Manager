namespace AynThorManager.Infrastructure.Tv;

public sealed class SenderApkLocator(string startDirectory)
{
    private const string BuiltApkRelativePath = "android/ThorTvSender/app/build/outputs/apk/release/app-release.apk";
    private const string BundledApkName = "thor-tv-sender.apk";
    private const int MaxLevelsUp = 8;

    public SenderApkLocator() : this(AppContext.BaseDirectory)
    {
    }

    public string? Find()
    {
        var bundled = Path.Combine(startDirectory, BundledApkName);
        return File.Exists(bundled) ? bundled : FindBuiltApkUpwards();
    }

    private string? FindBuiltApkUpwards()
    {
        var current = new DirectoryInfo(startDirectory);
        for (var level = 0; level <= MaxLevelsUp && current is not null; level++, current = current.Parent)
        {
            var candidate = Path.Combine(current.FullName, BuiltApkRelativePath);
            if (File.Exists(candidate))
                return candidate;
        }

        return null;
    }
}
