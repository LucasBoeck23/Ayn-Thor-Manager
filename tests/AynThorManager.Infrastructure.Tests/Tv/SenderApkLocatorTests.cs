using AynThorManager.Infrastructure.Tv;

namespace AynThorManager.Infrastructure.Tests.Tv;

public sealed class SenderApkLocatorTests : IDisposable
{
    private readonly string _root = Path.Combine(Path.GetTempPath(), "locator-" + Guid.NewGuid().ToString("N"));

    public SenderApkLocatorTests() => Directory.CreateDirectory(_root);

    public void Dispose() => Directory.Delete(_root, recursive: true);

    private string Touch(string relative)
    {
        var path = Path.Combine(_root, relative);
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        File.WriteAllText(path, "x");
        return path;
    }

    private string Folder(string relative)
    {
        var path = Path.Combine(_root, relative);
        Directory.CreateDirectory(path);
        return path;
    }

    [Fact]
    public void Finds_the_apk_built_in_the_repository_by_walking_up_from_the_binary_folder()
    {
        var apk = Touch("android/ThorTvSender/app/build/outputs/apk/release/app-release.apk");
        var binary = Folder("src/AynThorManager.Desktop/bin/Debug/net10.0");

        Assert.Equal(apk, new SenderApkLocator(binary).Find());
    }

    [Fact]
    public void Prefers_the_apk_bundled_next_to_the_executable()
    {
        Touch("android/ThorTvSender/app/build/outputs/apk/release/app-release.apk");
        var bundled = Touch("publish/thor-tv-sender.apk");

        Assert.Equal(bundled, new SenderApkLocator(Path.Combine(_root, "publish")).Find());
    }

    [Fact]
    public void Returns_null_when_nothing_is_found()
    {
        Assert.Null(new SenderApkLocator(Folder("vazio/a/b")).Find());
    }
}
