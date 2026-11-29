using System;
using System.IO;
using System.Net;
using System.Net.Http;
using System.Security.Cryptography;
using System.Text.Json;
using System.Text.RegularExpressions;
using System.Threading.Tasks;

namespace BatV2;

/// <summary>GitHub Releases updater. Update traffic follows the active Ãƒâ€ NET tunnel.</summary>
internal static class UpdateManager
{
    private const string ReleaseApi = "https://api.github.com/repos/Elmoshy/aenet/releases/latest";
    private const string LocalHttpProxy = "http://127.0.0.1:10809";
    private const long MaximumInstallerBytes = 150L * 1024 * 1024;

    internal sealed class Release
    {
        public Version Version { get; set; }
        public string Tag { get; set; }
        public string InstallerName { get; set; }
        public string InstallerUrl { get; set; }
        public string ChecksumsUrl { get; set; }
        public string Notes { get; set; }
    }

    internal static Version CurrentVersion
    {
        get
        {
            var v = typeof(UpdateManager).Assembly.GetName().Version ?? new Version(0, 0, 0);
            return new Version(Math.Max(0, v.Major), Math.Max(0, v.Minor), Math.Max(0, v.Build));
        }
    }

    internal static async Task<Release> CheckAsync(Func<bool> isTunnelActive)
    {
        if (isTunnelActive == null) throw new ArgumentNullException(nameof(isTunnelActive));
        var json = await ReadTextAsync(ReleaseApi, isTunnelActive()).ConfigureAwait(false);
        using (var document = JsonDocument.Parse(json))
        {
            var root = document.RootElement;
            if (GetBoolean(root, "draft") || GetBoolean(root, "prerelease"))
                throw new InvalidOperationException("GitHub did not return a stable release");

            var tag = GetString(root, "tag_name");
            if (string.IsNullOrWhiteSpace(tag)) throw new InvalidOperationException("Release version is missing");
            var versionText = tag.Trim().TrimStart('v', 'V');
            if (!Regex.IsMatch(versionText, @"^\d+\.\d+\.\d+$") || !Version.TryParse(versionText, out var version))
                throw new InvalidOperationException("The release version has an unsupported format");

            string installerName = "AENET-Windows-v" + versionText + "-Setup.exe";
            string installerUrl = null;
            string checksumsUrl = null;
            if (!root.TryGetProperty("assets", out var assets) || assets.ValueKind != JsonValueKind.Array)
                throw new InvalidOperationException("Release assets are missing");

            foreach (var asset in assets.EnumerateArray())
            {
                var name = GetString(asset, "name");
                var url = GetString(asset, "browser_download_url");
                if (string.Equals(name, installerName, StringComparison.Ordinal)) installerUrl = url;
                if (string.Equals(name, "SHA256SUMS.txt", StringComparison.Ordinal)) checksumsUrl = url;
            }

            ValidateReleaseAssetUrl(installerUrl);
            ValidateReleaseAssetUrl(checksumsUrl);
            return new Release
            {
                Version = new Version(version.Major, version.Minor, version.Build),
                Tag = tag,
                InstallerName = installerName,
                InstallerUrl = installerUrl,
                ChecksumsUrl = checksumsUrl,
                Notes = GetString(root, "body") ?? string.Empty
            };
        }
    }

    internal static async Task<string> DownloadAndVerifyAsync(Release release, Func<bool> isTunnelActive)
    {
        if (release == null) throw new ArgumentNullException(nameof(release));
        if (isTunnelActive == null) throw new ArgumentNullException(nameof(isTunnelActive));

        var checksumText = await ReadTextAsync(release.ChecksumsUrl, isTunnelActive()).ConfigureAwait(false);
        string expectedHash = null;
        foreach (Match match in Regex.Matches(checksumText, @"(?m)^([a-fA-F0-9]{64})\s+\*?(.+?)\s*$"))
        {
            if (string.Equals(Path.GetFileName(match.Groups[2].Value.Trim()), release.InstallerName, StringComparison.Ordinal))
            {
                expectedHash = match.Groups[1].Value.ToLowerInvariant();
                break;
            }
        }
        if (expectedHash == null) throw new InvalidDataException("The Windows installer checksum is missing from SHA256SUMS.txt");

        var folder = Path.Combine(Path.GetTempPath(), "AENET-Update");
        Directory.CreateDirectory(folder);
        var destination = Path.Combine(folder, "AENET-" + release.Version + "-Setup.exe");
        if (File.Exists(destination)) File.Delete(destination);

        try
        {
            using (var client = CreateClient(isTunnelActive()))
            using (var response = await SendGitHubGetAsync(client, release.InstallerUrl, HttpCompletionOption.ResponseHeadersRead).ConfigureAwait(false))
            {
                response.EnsureSuccessStatusCode();
                if (response.Content.Headers.ContentLength.HasValue && response.Content.Headers.ContentLength.Value > MaximumInstallerBytes)
                    throw new InvalidDataException("The installer is larger than the allowed size");

                using (var input = await response.Content.ReadAsStreamAsync().ConfigureAwait(false))
                using (var output = new FileStream(destination, FileMode.CreateNew, FileAccess.Write, FileShare.None, 81920, true))
                {
                    var buffer = new byte[81920];
                    long received = 0;
                    while (true)
                    {
                        int count = await input.ReadAsync(buffer, 0, buffer.Length).ConfigureAwait(false);
                        if (count == 0) break;
                        received += count;
                        if (received > MaximumInstallerBytes) throw new InvalidDataException("The installer is larger than the allowed size");
                        await output.WriteAsync(buffer, 0, count).ConfigureAwait(false);
                    }
                    await output.FlushAsync().ConfigureAwait(false);
                }
            }

            string actualHash;
            using (var sha = SHA256.Create())
            using (var stream = File.OpenRead(destination))
                actualHash = BitConverter.ToString(sha.ComputeHash(stream)).Replace("-", string.Empty).ToLowerInvariant();

            if (!string.Equals(actualHash, expectedHash, StringComparison.OrdinalIgnoreCase))
                throw new CryptographicException("SHA-256 verification failed. The downloaded installer was rejected");

            return destination;
        }
        catch
        {
            try { if (File.Exists(destination)) File.Delete(destination); } catch { }
            throw;
        }
    }

    private static async Task<string> ReadTextAsync(string url, bool useTunnelProxy)
    {
        ValidateReleaseAssetUrl(url, allowApi: true);
        using (var client = CreateClient(useTunnelProxy))
        using (var response = await SendGitHubGetAsync(client, url).ConfigureAwait(false))
        {
            response.EnsureSuccessStatusCode();
            return await response.Content.ReadAsStringAsync().ConfigureAwait(false);
        }
    }


    private static async Task<HttpResponseMessage> SendGitHubGetAsync(
        HttpClient client,
        string url,
        HttpCompletionOption completion = HttpCompletionOption.ResponseContentRead)
    {
        var current = new Uri(url, UriKind.Absolute);

        for (int attempt = 0; attempt < 6; attempt++)
        {
            ValidateRedirectUri(current);

            using (var request = new HttpRequestMessage(HttpMethod.Get, current))
            {
                var response = await client.SendAsync(request, completion).ConfigureAwait(false);

                int status = (int)response.StatusCode;
                bool redirect = status == 301 || status == 302 || status == 303 ||
                                status == 307 || status == 308;

                if (!redirect)
                {
                    if (response.RequestMessage?.RequestUri == null)
                    {
                        response.Dispose();
                        throw new InvalidDataException("The final download URL could not be verified");
                    }

                    try
                    {
                        ValidateRedirectUri(response.RequestMessage.RequestUri);
                    }
                    catch
                    {
                        response.Dispose();
                        throw;
                    }

                    return response;
                }

                var location = response.Headers.Location;
                response.Dispose();

                if (location == null)
                    throw new InvalidDataException("GitHub returned an invalid redirect");

                current = location.IsAbsoluteUri
                    ? location
                    : new Uri(current, location);
            }
        }

        throw new InvalidDataException("Too many GitHub redirects");
    }

    private static void ValidateRedirectUri(Uri uri)
    {
        if (uri == null || uri.Scheme != Uri.UriSchemeHttps ||
            !string.IsNullOrEmpty(uri.UserInfo) || uri.Port != 443)
            throw new InvalidDataException("An unsafe update redirect was rejected");

        string host = uri.Host.ToLowerInvariant();

        bool allowed =
            host == "api.github.com" ||
            host == "github.com" ||
            host == "release-assets.githubusercontent.com" ||
            host == "objects.githubusercontent.com";

        if (!allowed)
            throw new InvalidDataException("The update redirect points to an untrusted host");

        if (host == "github.com" &&
            !uri.AbsolutePath.StartsWith("/Elmoshy/aenet/releases/download/", StringComparison.Ordinal))
            throw new InvalidDataException("The redirect does not belong to Ã†NET releases");

        if (host == "api.github.com" &&
            !uri.AbsolutePath.StartsWith("/repos/Elmoshy/aenet/releases/latest", StringComparison.Ordinal))
            throw new InvalidDataException("The API redirect does not belong to Ã†NET");
    }
    private static HttpClient CreateClient(bool useTunnelProxy)
    {
        var handler = new HttpClientHandler
        {
            UseProxy = useTunnelProxy,
            AutomaticDecompression = DecompressionMethods.GZip | DecompressionMethods.Deflate,
            AllowAutoRedirect = false
        };
        if (useTunnelProxy) handler.Proxy = new WebProxy(LocalHttpProxy);
        var client = new HttpClient(handler) { Timeout = TimeSpan.FromMinutes(5) };
        client.DefaultRequestHeaders.UserAgent.ParseAdd("AENET-Windows-Updater");
        client.DefaultRequestHeaders.Accept.ParseAdd("application/vnd.github+json");
        return client;
    }

    private static void ValidateReleaseAssetUrl(string url, bool allowApi = false)
    {
        if (!Uri.TryCreate(url, UriKind.Absolute, out var uri) || uri.Scheme != Uri.UriSchemeHttps)
            throw new InvalidDataException("GitHub returned an invalid download URL");
        bool validHost = string.Equals(uri.Host, "github.com", StringComparison.OrdinalIgnoreCase) ||
                         (allowApi && string.Equals(uri.Host, "api.github.com", StringComparison.OrdinalIgnoreCase));
        if (!validHost) throw new InvalidDataException("The update URL is not hosted on GitHub");
        if (string.Equals(uri.Host, "github.com", StringComparison.OrdinalIgnoreCase) &&
            !uri.AbsolutePath.StartsWith("/Elmoshy/aenet/releases/download/", StringComparison.Ordinal))
            throw new InvalidDataException("The update URL does not belong to the Ãƒâ€ NET releases");
    }

    private static string GetString(JsonElement element, string property)
    {
        return element.TryGetProperty(property, out var value) && value.ValueKind == JsonValueKind.String
            ? value.GetString()
            : null;
    }

    private static bool GetBoolean(JsonElement element, string property)
    {
        return element.TryGetProperty(property, out var value) && value.ValueKind == JsonValueKind.True;
    }
}
