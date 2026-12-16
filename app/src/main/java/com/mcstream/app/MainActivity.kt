package com.mcstream.app

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private val Page = Color(0xFF08090D)
private val Panel = Color(0xFF171923)
private val Accent = Color(0xFFB8C5FF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MCStreamApp() }
    }
}

data class MediaEntry(
    val id: String,
    val title: String,
    val overview: String = "",
    val poster: String = "",
    val type: String = "series",
    val year: String = ""
)

data class EpisodeEntry(val name: String, val season: Int, val number: Int, val summary: String)
data class AddonEntry(val url: String, val name: String, val addonId: String, val catalogs: String)
data class StreamEntry(val addonName: String, val title: String, val url: String, val subtitleUrl: String = "")
data class CloudPluginEntry(
    val name: String,
    val internalName: String = "",
    val version: String = "",
    val description: String = "",
    val tvTypes: String = "",
    val authors: String = "",
    val pluginUrl: String = ""
)
data class CloudRepoEntry(
    val url: String,
    val name: String,
    val description: String,
    val pluginCount: Int,
    val plugins: List<CloudPluginEntry>
)

private object McApi {
    private suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12000
            readTimeout = 15000
            setRequestProperty("User-Agent", "MCStream-Android/1.1")
        }
        try {
            if (connection.responseCode !in 200..299) error("HTTP ${connection.responseCode}")
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally { connection.disconnect() }
    }

    suspend fun searchShows(query: String): List<MediaEntry> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val array = JSONArray(get("https://api.tvmaze.com/search/shows?q=$encoded"))
        return (0 until array.length()).mapNotNull { i ->
            val show = array.optJSONObject(i)?.optJSONObject("show") ?: return@mapNotNull null
            MediaEntry(
                id = show.optString("id"), title = show.optString("name"),
                overview = cleanHtml(show.optString("summary")),
                poster = show.optJSONObject("image")?.optString("medium", "") ?: "",
                type = "series", year = show.optString("premiered").take(4)
            )
        }
    }

    suspend fun popularShows(): List<MediaEntry> {
        val array = JSONArray(get("https://api.tvmaze.com/shows?page=0"))
        return (0 until minOf(array.length(), 30)).mapNotNull { i ->
            val show = array.optJSONObject(i) ?: return@mapNotNull null
            MediaEntry(show.optString("id"), show.optString("name"), cleanHtml(show.optString("summary")),
                show.optJSONObject("image")?.optString("medium", "") ?: "", "series", show.optString("premiered").take(4))
        }
    }

    suspend fun episodes(showId: String): List<EpisodeEntry> {
        val array = JSONArray(get("https://api.tvmaze.com/shows/$showId/episodes"))
        return (0 until array.length()).mapNotNull { i ->
            val ep = array.optJSONObject(i) ?: return@mapNotNull null
            EpisodeEntry(ep.optString("name"), ep.optInt("season"), ep.optInt("number"), cleanHtml(ep.optString("summary")))
        }
    }

    suspend fun searchMovies(query: String, apiKey: String): List<MediaEntry> {
        if (apiKey.isBlank()) return emptyList()
        val encoded = URLEncoder.encode(query, "UTF-8")
        val json = JSONObject(get("https://api.themoviedb.org/3/search/movie?api_key=${URLEncoder.encode(apiKey, "UTF-8")}&query=$encoded"))
        val array = json.optJSONArray("results") ?: JSONArray()
        return (0 until array.length()).mapNotNull { i ->
            val movie = array.optJSONObject(i) ?: return@mapNotNull null
            MediaEntry(movie.optString("id"), movie.optString("title"), movie.optString("overview"),
                movie.optString("poster_path").takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/w342$it" } ?: "",
                "movie", movie.optString("release_date").take(4))
        }
    }

    suspend fun installStremioAddon(rawUrl: String): AddonEntry {
        val base = rawUrl.trim().removeSuffix("/")
        require(base.startsWith("https://")) { "নিরাপত্তার জন্য HTTPS Add-on URL ব্যবহার করো" }
        val manifest = JSONObject(get("$base/manifest.json"))
        val catalogs = manifest.optJSONArray("catalogs") ?: JSONArray()
        val names = (0 until catalogs.length()).mapNotNull { catalogs.optJSONObject(it)?.optString("name") }
        val resources = manifest.optJSONArray("resources")
        val supportsStreams = resources?.let { arr -> (0 until arr.length()).any { i ->
            val item = arr.opt(i)
            if (item is JSONObject) item.optString("name") == "stream" else item.toString() == "stream"
        } } ?: false
        require(supportsStreams) { "এই Add-on-এর manifest-এ stream resource নেই" }
        return AddonEntry(base, manifest.optString("name", "Stremio Add-on"), manifest.optString("id"), names.joinToString())
    }

    suspend fun inspectCloudStreamRepo(rawUrl: String): CloudRepoEntry {
        val url = rawUrl.trim()
        require(url.startsWith("https://")) { "নিরাপত্তার জন্য HTTPS repository URL ব্যবহার করো" }

        fun parsePluginArray(array: JSONArray): List<CloudPluginEntry> =
            (0 until array.length()).mapNotNull { index ->
                val obj = array.optJSONObject(index) ?: return@mapNotNull null
                val name = obj.optString("name")
                    .ifBlank { obj.optString("pluginName") }
                    .ifBlank { obj.optString("internalName") }
                if (name.isBlank()) return@mapNotNull null
                val tvTypes = obj.optJSONArray("tvTypes")?.let { values ->
                    (0 until values.length()).mapNotNull { values.optString(it).takeIf(String::isNotBlank) }.joinToString(", ")
                }.orEmpty()
                val authors = obj.optJSONArray("authors")?.let { values ->
                    (0 until values.length()).mapNotNull { values.optString(it).takeIf(String::isNotBlank) }.joinToString(", ")
                }.orEmpty()
                CloudPluginEntry(
                    name = name,
                    internalName = obj.optString("internalName"),
                    version = obj.optString("version"),
                    description = obj.optString("description"),
                    tvTypes = tvTypes,
                    authors = authors,
                    pluginUrl = obj.optString("url").ifBlank { obj.optString("jarUrl") }
                )
            }

        val rootText = get(url)
        val rootValue = rootText.trim()
        val plugins = mutableListOf<CloudPluginEntry>()
        var repoName = URL(url).host
        var repoDescription = "CloudStream plugin repository"

        if (rootValue.startsWith("[")) {
            // A plugins.json file is a JSON Array of plugin metadata objects.
            plugins += parsePluginArray(JSONArray(rootValue))
            repoName = "CloudStream Plugins"
        } else {
            // A repo.json file is a JSON Object, often containing pluginLists URLs.
            val root = JSONObject(rootValue)
            repoName = root.optString("name")
                .ifBlank { root.optString("repository") }
                .ifBlank { URL(url).host }
            repoDescription = root.optString("description")
                .ifBlank { "CloudStream extension repository" }

            root.optJSONArray("plugins")?.let { plugins += parsePluginArray(it) }

            val pluginLists = root.optJSONArray("pluginLists") ?: JSONArray()
            for (i in 0 until pluginLists.length()) {
                val item = pluginLists.opt(i)
                val listUrl = when (item) {
                    is String -> item
                    is JSONObject -> item.optString("url")
                    else -> ""
                }
                if (listUrl.isBlank()) continue
                require(listUrl.startsWith("https://")) { "pluginLists-এর প্রতিটি URL HTTPS হতে হবে" }
                val listText = get(listUrl).trim()
                if (listText.startsWith("[")) {
                    plugins += parsePluginArray(JSONArray(listText))
                } else {
                    // Some repositories wrap plugin metadata in an object.
                    val listObject = JSONObject(listText)
                    val array = listObject.optJSONArray("plugins") ?: JSONArray()
                    plugins += parsePluginArray(array)
                }
            }
        }

        val uniquePlugins = plugins.distinctBy {
            it.internalName.ifBlank { it.name }.lowercase()
        }
        return CloudRepoEntry(url, repoName, repoDescription, uniquePlugins.size, uniquePlugins)
    }

    suspend fun findStreams(addons: List<AddonEntry>, contentType: String, contentId: String): List<StreamEntry> {
        require(contentType == "movie" || contentType == "series")
        require(contentId.matches(Regex("[A-Za-z0-9._:-]{2,180}"))) { "Stremio ID সঠিক নয়" }
        return addons.flatMap { addon ->
            runCatching {
                val encodedId = URLEncoder.encode(contentId, "UTF-8").replace("+", "%20")
                val json = JSONObject(get("${addon.url}/stream/$contentType/$encodedId.json"))
                val array = json.optJSONArray("streams") ?: JSONArray()
                (0 until array.length()).mapNotNull { i ->
                    val obj = array.optJSONObject(i) ?: return@mapNotNull null
                    val url = obj.optString("url").ifBlank { obj.optString("externalUrl") }
                    if (!url.startsWith("https://")) return@mapNotNull null
                    val subtitles = obj.optJSONArray("subtitles")
                    val subtitle = subtitles?.let { a -> (0 until a.length()).mapNotNull { j ->
                        a.optJSONObject(j)?.optString("url")?.takeIf { it.startsWith("https://") }
                    }.firstOrNull() } ?: ""
                    StreamEntry(addon.name, obj.optString("title").ifBlank { obj.optString("name").ifBlank { "Stream ${i + 1}" } }, url, subtitle)
                }
            }.getOrDefault(emptyList())
        }
    }

    private fun cleanHtml(value: String): String = value.replace(Regex("<[^>]*>"), " ").replace("&nbsp;", " ").replace("&amp;", "&").trim()
}

@Composable
fun MCStreamApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("mcstream", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf("Home") }
    var query by remember { mutableStateOf("") }
    var tmdbKey by remember { mutableStateOf(prefs.getString("tmdb_key", "") ?: "") }
    var items by remember { mutableStateOf<List<MediaEntry>>(emptyList()) }
    var selected by remember { mutableStateOf<MediaEntry?>(null) }
    var episodes by remember { mutableStateOf<List<EpisodeEntry>>(emptyList()) }
    var status by remember { mutableStateOf("TVMaze API সংযুক্ত — সিরিজ ক্যাটালগ প্রস্তুত") }
    var busy by remember { mutableStateOf(false) }
    var streamUrl by remember { mutableStateOf("") }
    var subtitleUrl by remember { mutableStateOf("") }
    var playerTitle by remember { mutableStateOf("") }
    var showPlayer by remember { mutableStateOf(false) }
    var addonUrl by remember { mutableStateOf("") }
    var stremioId by remember { mutableStateOf("") }
    var streamResults by remember { mutableStateOf<List<StreamEntry>>(emptyList()) }
    var addons by remember { mutableStateOf(loadAddons(prefs)) }
    var extensionManager by remember { mutableStateOf("Stremio") }
    var cloudRepoUrl by remember { mutableStateOf("") }
    var cloudRepos by remember { mutableStateOf(loadCloudRepos(prefs)) }
    var installedCloudPlugins by remember { mutableStateOf(loadCloudInstalled(prefs)) }
    var selectedCloudPlugin by remember { mutableStateOf<CloudPluginEntry?>(null) }
    var watchlist by remember { mutableStateOf(loadSaved(prefs, "watchlist")) }
    var history by remember { mutableStateOf(loadSaved(prefs, "history")) }

    LaunchedEffect(tab) {
        if (tab == "Home" && items.isEmpty()) {
            busy = true
            runCatching { McApi.popularShows() }.onSuccess { items = it; status = "TVMaze থেকে জনপ্রিয় সিরিজ লোড হয়েছে" }
                .onFailure { status = "API error: ${it.message}" }
            busy = false
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(background = Page, surface = Panel, primary = Accent, onBackground = Color.White, onSurface = Color.White)) {
        if (showPlayer) {
            PlayerScreen(title = playerTitle, url = streamUrl, subtitleUrl = subtitleUrl,
                onSubtitleChange = { subtitleUrl = it }, onClose = { showPlayer = false })
        } else {
            selectedCloudPlugin?.let { plugin ->
                val pluginKey = cloudPluginKey(plugin)
                AlertDialog(
                    onDismissRequest = { selectedCloudPlugin = null },
                    title = { Text(plugin.name) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("ID: ${plugin.internalName.ifBlank { "N/A" }}")
                            Text("Version: ${plugin.version.ifBlank { "Unknown" }}")
                            Text("Types: ${plugin.tvTypes.ifBlank { "Not specified" }}")
                            Text("Authors: ${plugin.authors.ifBlank { "Not specified" }}")
                            Text(plugin.description.ifBlank { "No description supplied by repository." })
                            Text("নিরাপত্তা: এই build-এ plugin package execute করা হয় না। ‘My Extensions’-এ যোগ করলে শুধু metadata ও version স্থানীয়ভাবে সংরক্ষিত হবে।", color = Color(0xFFFFCC80))
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            installedCloudPlugins = installedCloudPlugins + (pluginKey to plugin.version)
                            saveCloudInstalled(prefs, installedCloudPlugins)
                            selectedCloudPlugin = null
                            status = "${plugin.name} My Extensions-এ যোগ হয়েছে (metadata only)"
                        }) { Text(if (installedCloudPlugins.containsKey(pluginKey)) "Update saved version" else "Add to My Extensions") }
                    },
                    dismissButton = {
                        TextButton(onClick = { selectedCloudPlugin = null }) { Text("Close") }
                    }
                )
            }
            Scaffold(containerColor = Page, bottomBar = {
                NavigationBar(containerColor = Panel) {
                    listOf("Home" to Icons.Default.Home, "Search" to Icons.Default.Search,
                        "Series" to Icons.Default.LiveTv, "Extensions" to Icons.Default.Extension,
                        "Library" to Icons.Default.VideoLibrary, "Settings" to Icons.Default.Settings).forEach { (name, icon) ->
                        NavigationBarItem(selected = tab == name, onClick = { tab = name }, icon = { Icon(icon, null) },
                            label = { Text(name, fontSize = 9.sp) })
                    }
                }
            }) { padding ->
                LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("MCStream", fontSize = 27.sp, fontWeight = FontWeight.Bold)
                            Text("v1.2", color = Accent)
                        }
                    }
                    item { Text(status, color = Color.LightGray, fontSize = 12.sp) }
                    when (tab) {
                        "Search" -> {
                            item {
                                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Movie বা Series খুঁজুন") }, trailingIcon = {
                                    IconButton(enabled = !busy && query.isNotBlank(), onClick = {
                                        scope.launch {
                                            busy = true
                                            runCatching { McApi.searchShows(query) + McApi.searchMovies(query, tmdbKey) }
                                                .onSuccess { items = it; status = "${it.size}টি ফলাফল পাওয়া গেছে" }
                                                .onFailure { status = "Search error: ${it.message}" }
                                            busy = false
                                        }
                                    }) { Icon(Icons.Default.Search, null) }
                                })
                            }
                            item { Text("সিরিজ: TVMaze · মুভি: TMDB API key প্রয়োজন", color = Color.Gray, fontSize = 12.sp) }
                        }
                        "Home", "Series" -> item { Text(if (tab == "Home") "Discover Series" else "Series Catalog", color = Accent, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                        "Extensions" -> {
                            item { Text("Extension Managers", color = Accent, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                            item {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(selected = extensionManager == "Stremio", onClick = { extensionManager = "Stremio" }, label = { Text("Stremio") })
                                    FilterChip(selected = extensionManager == "CloudStream", onClick = { extensionManager = "CloudStream" }, label = { Text("CloudStream") })
                                }
                            }
                            if (extensionManager == "Stremio") {
                                item { Text("Stremio Add-on Manager", color = Accent, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }
                                item { Text("Stremio-compatible HTTPS manifest URL যোগ করো।", color = Color.LightGray) }
                                item { OutlinedTextField(addonUrl, { addonUrl = it }, Modifier.fillMaxWidth(), label = { Text("https://example.com (manifest base URL)") }) }
                                item { Button(enabled = addonUrl.isNotBlank() && !busy, onClick = {
                                    scope.launch {
                                        busy = true
                                        runCatching { McApi.installStremioAddon(addonUrl) }.onSuccess { addon ->
                                            addons = addons.filterNot { it.url == addon.url } + addon
                                            saveAddons(prefs, addons); addonUrl = ""; status = "${addon.name} ইনস্টল হয়েছে"
                                        }.onFailure { status = "Add-on install ব্যর্থ: ${it.message}" }
                                        busy = false
                                    }
                                }) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("Install Stremio Add-on") } }
                                items(addons) { addon ->
                                    InfoCard(addon.name, "ID: ${addon.addonId}\nCatalogs: ${addon.catalogs.ifBlank { "manifest পাওয়া গেছে; catalog নেই" }}\n${addon.url}") {
                                        addons = addons.filterNot { it.url == addon.url }; saveAddons(prefs, addons)
                                    }
                                }
                                item { InfoCard("Stremio support", "বর্তমানে manifest যাচাই ও stream resource lookup আছে। কেবল অনুমোদিত direct HTTPS video URL চালানো যাবে।") }
                            } else {
                                item { Text("CloudStream Repository Manager", color = Accent, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }
                                item { Text("HTTPS repo.json অথবা plugins.json URL যোগ করো। Plugin-এর বিস্তারিত দেখো, My Extensions-এ metadata সংরক্ষণ করো এবং repository refresh করে version পরিবর্তন যাচাই করো।", color = Color.LightGray) }
                                item { OutlinedTextField(cloudRepoUrl, { cloudRepoUrl = it }, Modifier.fillMaxWidth(), label = { Text("CloudStream repo.json / plugins.json HTTPS URL") }) }
                                item { Button(enabled = cloudRepoUrl.isNotBlank() && !busy, onClick = {
                                    scope.launch {
                                        busy = true
                                        runCatching { McApi.inspectCloudStreamRepo(cloudRepoUrl) }.onSuccess { repo ->
                                            cloudRepos = cloudRepos.filterNot { it.url == repo.url } + repo
                                            saveCloudRepos(prefs, cloudRepos); cloudRepoUrl = ""; status = "${repo.name} repository যোগ হয়েছে"
                                        }.onFailure { status = "Repository যাচাই ব্যর্থ: ${it.message}" }
                                        busy = false
                                    }
                                }) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("Add Repository") } }
                                items(cloudRepos) { repo ->
                                    Column(
                                        Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp)).padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(repo.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                        Text(repo.description, color = Color.LightGray, fontSize = 13.sp)
                                        Text("Plugins: ${repo.pluginCount}", color = Accent, fontWeight = FontWeight.SemiBold)
                                        repo.plugins.take(30).forEach { plugin ->
                                            val pluginKey = cloudPluginKey(plugin)
                                            val savedVersion = installedCloudPlugins[pluginKey]
                                            Column(Modifier.fillMaxWidth().background(Page, RoundedCornerShape(10.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                Text(plugin.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                                                Text("Version: ${plugin.version.ifBlank { "Unknown" }} · ${plugin.tvTypes.ifBlank { "Type unspecified" }}", color = Color.LightGray, fontSize = 12.sp)
                                                if (savedVersion != null) Text(if (savedVersion == plugin.version) "My Extensions · Saved" else "Update available: $savedVersion → ${plugin.version}", color = Accent, fontSize = 11.sp)
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    OutlinedButton(onClick = { selectedCloudPlugin = plugin }) { Text("Details") }
                                                    Button(onClick = {
                                                        installedCloudPlugins = installedCloudPlugins + (pluginKey to plugin.version)
                                                        saveCloudInstalled(prefs, installedCloudPlugins)
                                                        status = "${plugin.name} My Extensions-এ যোগ হয়েছে (metadata only)"
                                                    }) { Text(if (savedVersion == null) "Add" else "Save version") }
                                                    if (savedVersion != null) TextButton(onClick = {
                                                        installedCloudPlugins = installedCloudPlugins - pluginKey
                                                        saveCloudInstalled(prefs, installedCloudPlugins)
                                                    }) { Text("Remove") }
                                                }
                                            }
                                        }
                                        if (repo.plugins.size > 30) Text("আরও ${repo.plugins.size - 30}টি Plugin metadata আছে।", color = Color.LightGray, fontSize = 12.sp)
                                        Text(repo.url, color = Color.Gray, fontSize = 10.sp)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(enabled = !busy, onClick = {
                                                scope.launch {
                                                    busy = true
                                                    runCatching { McApi.inspectCloudStreamRepo(repo.url) }
                                                        .onSuccess { refreshed ->
                                                            cloudRepos = cloudRepos.map { if (it.url == repo.url) refreshed else it }
                                                            saveCloudRepos(prefs, cloudRepos)
                                                            status = "${refreshed.name} refresh হয়েছে · ${refreshed.pluginCount}টি Plugin"
                                                        }
                                                        .onFailure { status = "Refresh ব্যর্থ: ${it.message}" }
                                                    busy = false
                                                }
                                            }) { Text("Refresh") }
                                            OutlinedButton(onClick = {
                                                cloudRepos = cloudRepos.filterNot { it.url == repo.url }
                                                saveCloudRepos(prefs, cloudRepos)
                                            }) { Text("Remove Repository") }
                                        }
                                    }
                                }
                                item { InfoCard("My Extensions & Runtime", "Add/Save version করলে Plugin metadata এই ডিভাইসে সংরক্ষিত হয়; Refresh দিয়ে repository-র version পরিবর্তন দেখা যায়। এই সংস্করণে CloudStream-এর executable Kotlin/Java runtime নেই, তাই কোনো third-party plugin package download বা execute করা হয় না। কেবল নিজস্ব/অনুমোদিত provider adapter যুক্ত করা যাবে।") }
                                item { Text("My Extensions · ${installedCloudPlugins.size}", color = Accent, fontWeight = FontWeight.Bold) }
                                items(installedCloudPlugins.entries.toList(), key = { it.key }) { saved ->
                                    InfoCard(saved.key, "Saved version: ${saved.value}\nMetadata only — runtime execution disabled") {
                                        installedCloudPlugins = installedCloudPlugins - saved.key
                                        saveCloudInstalled(prefs, installedCloudPlugins)
                                    }
                                }
                            }
                        }
                        "Library" -> {
                            item { Text("Watchlist", color = Accent, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                            items(watchlist) { saved -> MediaRow(saved, onClick = { selected = saved; loadEpisodes(saved, scope, { episodes = it }, { status = it }) }) }
                            item { Text("Watch History", color = Accent, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                            items(history) { saved -> MediaRow(saved, onClick = { selected = saved; loadEpisodes(saved, scope, { episodes = it }, { status = it }) }) }
                        }
                        "Settings" -> {
                            item { Text("Settings", color = Accent, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                            item { OutlinedTextField(tmdbKey, { tmdbKey = it; prefs.edit().putString("tmdb_key", it).apply() }, Modifier.fillMaxWidth(), label = { Text("TMDB API key (optional)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)) }
                            item { InfoCard("Content API", "TVMaze API: সিরিজ সার্চ, জনপ্রিয় সিরিজ ও এপিসোড। TMDB API key দিলে Movie search চালু হবে।") }
                            item { InfoCard("Player & Subtitles", "Media3 ExoPlayer · MP4, HLS এবং DASH (সোর্স সমর্থন করলে)। SRT/VTT/WebVTT সাবটাইটেল URL দেওয়া যাবে।") }
                            item { InfoCard("Downloads", "শুধু সরাসরি ডাউনলোড অনুমোদিত মিডিয়া URL-এর জন্য Android Download Manager ব্যবহার করা হয়।") }
                            item { InfoCard("Privacy", "কোনো অ্যাকাউন্ট/ট্র্যাকিং ব্যাকএন্ড নেই। API key এই ডিভাইসের SharedPreferences-এ রাখা হয়।") }
                        }
                    }
                    if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    if (tab == "Home" || tab == "Search" || tab == "Series") {
                        items(items) { entry -> MediaRow(entry,
                            onClick = {
                                selected = entry
                                if (entry.type == "series") loadEpisodes(entry, scope, { episodes = it }, { status = it })
                                else episodes = emptyList()
                            }) }
                    }
                    selected?.let { entry ->
                        item {
                            Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(16.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(entry.title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                Text("${entry.type.uppercase()} · ${entry.year}", color = Accent)
                                Text(entry.overview.ifBlank { "বর্ণনা পাওয়া যায়নি" }, color = Color.LightGray)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = {
                                        watchlist = if (watchlist.any { it.id == entry.id && it.type == entry.type }) watchlist.filterNot { it.id == entry.id && it.type == entry.type } else watchlist + entry
                                        saveSaved(prefs, "watchlist", watchlist)
                                    }) { Text(if (watchlist.any { it.id == entry.id && it.type == entry.type }) "Saved ✓" else "Watchlist +") }
                                    OutlinedButton(onClick = { streamUrl = ""; playerTitle = entry.title; showPlayer = true }) { Text("Open Player") }
                                }
                                if (entry.type == "series") {
                                    Text("Episodes", color = Accent, fontWeight = FontWeight.Bold)
                                    episodes.forEach { ep -> Text("S${ep.season} · E${ep.number} — ${ep.name}", color = Color.White) }
                                }
                                Divider(color = Color.DarkGray)
                                Text("Stremio Add-on Stream Search", color = Accent, fontWeight = FontWeight.Bold)
                                Text("TMDB/TVMaze ID দিয়ে Stremio stream পাওয়া যায় না। Add-on-এর নিজস্ব IMDb বা অন্য Stremio ID এখানে দাও (যেমন tt...)", color = Color.LightGray, fontSize = 12.sp)
                                OutlinedTextField(stremioId, { stremioId = it }, Modifier.fillMaxWidth(), label = { Text("Stremio content ID (যেমন tt1234567)") })
                                Button(enabled = addons.isNotEmpty() && stremioId.isNotBlank() && !busy, onClick = {
                                    scope.launch {
                                        busy = true; streamResults = emptyList()
                                        val kind = if (entry.type == "movie") "movie" else "series"
                                        runCatching { McApi.findStreams(addons, kind, stremioId.trim()) }
                                            .onSuccess { streamResults = it; status = if (it.isEmpty()) "কোনো HTTPS stream পাওয়া যায়নি। ID/Provider যাচাই করো।" else "${it.size}টি stream পাওয়া গেছে" }
                                            .onFailure { status = "Stream search error: ${it.message}" }
                                        busy = false
                                    }
                                }) { Icon(Icons.Default.Search, null); Spacer(Modifier.width(6.dp)); Text("Find Streams") }
                                streamResults.forEach { stream ->
                                    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(stream.title, fontWeight = FontWeight.SemiBold)
                                        Text("Provider: ${stream.addonName}", color = Color.LightGray, fontSize = 12.sp)
                                        Button(onClick = {
                                            streamUrl = stream.url
                                            if (stream.subtitleUrl.isNotBlank()) subtitleUrl = stream.subtitleUrl
                                            playerTitle = "${entry.title} · ${stream.title}"
                                            showPlayer = true
                                            history = (history.filterNot { it.id == entry.id && it.type == entry.type } + entry).takeLast(50)
                                            saveSaved(prefs, "history", history)
                                        }) { Icon(Icons.Default.PlayArrow, null); Text("Play") }
                                    }
                                }
                                OutlinedTextField(streamUrl, { streamUrl = it }, Modifier.fillMaxWidth(), label = { Text("অথবা অনুমোদিত direct video URL") })
                                OutlinedTextField(subtitleUrl, { subtitleUrl = it }, Modifier.fillMaxWidth(), label = { Text("Subtitle URL (.srt / .vtt, optional)") })
                                Button(enabled = streamUrl.startsWith("https://"), onClick = {
                                    playerTitle = entry.title; showPlayer = true
                                    history = (history.filterNot { it.id == entry.id && it.type == entry.type } + entry).takeLast(50)
                                    saveSaved(prefs, "history", history)
                                }) { Icon(Icons.Default.PlayArrow, null); Text("Play authorized stream") }
                                OutlinedButton(enabled = streamUrl.startsWith("https://"), onClick = { enqueueDownload(context, streamUrl, entry.title); status = "ডাউনলোড কিউতে যোগ হয়েছে" }) {
                                    Icon(Icons.Default.Download, null); Text("Download")
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(18.dp)) }
                }
            }
        }
    }
}

private fun loadEpisodes(entry: MediaEntry, scope: kotlinx.coroutines.CoroutineScope, onResult: (List<EpisodeEntry>) -> Unit, onStatus: (String) -> Unit) {
    if (entry.type != "series") return
    scope.launch {
        runCatching { McApi.episodes(entry.id) }.onSuccess { onResult(it); onStatus("${it.size}টি episode লোড হয়েছে") }
            .onFailure { onStatus("Episode API error: ${it.message}") }
    }
}

@Composable
private fun MediaRow(entry: MediaEntry, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp)).clickable { onClick() }.padding(14.dp)) {
        Text(entry.title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
        Text("${entry.type.uppercase()} · ${entry.year}", color = Accent, fontSize = 11.sp)
        if (entry.overview.isNotBlank()) Text(entry.overview.take(180), color = Color.LightGray, fontSize = 13.sp)
        Text("Details খুলতে চাপুন", color = Accent, fontSize = 12.sp)
    }
}

@Composable
private fun InfoCard(title: String, detail: String, onRemove: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(16.dp)).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            if (onRemove != null) IconButton(onClick = onRemove) { Icon(Icons.Default.Delete, "Remove") }
        }
        Text(detail, color = Color(0xFFAAAEBB), fontSize = 13.sp, lineHeight = 19.sp)
    }
}

@Composable
private fun PlayerScreen(title: String, url: String, subtitleUrl: String, onSubtitleChange: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var subtitleInput by remember(subtitleUrl) { mutableStateOf(subtitleUrl) }
    var playerError by remember { mutableStateOf("") }
    val player = remember {
        ExoPlayer.Builder(context).build()
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(url, subtitleUrl) {
        if (url.startsWith("https://")) {
            val builder = MediaItem.Builder().setUri(url)
            if (subtitleUrl.startsWith("https://")) {
                val mime = if (subtitleUrl.substringBefore('?').endsWith(".vtt", true)) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP
                builder.setSubtitleConfigurations(listOf(MediaItem.SubtitleConfiguration.Builder(Uri.parse(subtitleUrl)).setMimeType(mime).setLanguage("und").setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()))
            }
            player.setMediaItem(builder.build()); player.prepare(); player.playWhenReady = true
            playerError = ""
        } else playerError = "প্রথমে Details থেকে অনুমোদিত HTTPS video URL দিন।"
    }
    Column(Modifier.fillMaxSize().background(Page).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Default.ArrowBack, null) }
            Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        AndroidView(factory = { ctx -> PlayerView(ctx).apply { this.player = player; layoutParams = FrameLayout.LayoutParams(-1, -1) } }, modifier = Modifier.fillMaxWidth().weight(1f))
        if (playerError.isNotBlank()) Text(playerError, color = Color.Yellow)
        OutlinedTextField(subtitleInput, { subtitleInput = it }, Modifier.fillMaxWidth(), label = { Text("Subtitle URL (.srt / .vtt)") })
        Button(onClick = { onSubtitleChange(subtitleInput) }, modifier = Modifier.fillMaxWidth()) { Text("Apply subtitle") }
        Text("Player: Media3 ExoPlayer · HLS / DASH / MP4 (source-dependent)", color = Color.LightGray, fontSize = 11.sp)
    }
}

private fun enqueueDownload(context: Context, url: String, title: String) {
    if (!url.startsWith("https://")) return
    val request = DownloadManager.Request(Uri.parse(url))
        .setTitle(title.ifBlank { "MCStream download" })
        .setDescription("MCStream authorized media download")
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setAllowedOverMetered(true).setAllowedOverRoaming(false)
    val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    manager.enqueue(request)
}

private fun loadSaved(prefs: android.content.SharedPreferences, key: String): List<MediaEntry> = runCatching {
    val array = JSONArray(prefs.getString(key, "[]"))
    (0 until array.length()).mapNotNull { i -> array.optJSONObject(i)?.let { MediaEntry(it.optString("id"), it.optString("title"), it.optString("overview"), it.optString("poster"), it.optString("type"), it.optString("year")) } }
}.getOrDefault(emptyList())

private fun saveSaved(prefs: android.content.SharedPreferences, key: String, list: List<MediaEntry>) {
    val array = JSONArray()
    list.forEach { array.put(JSONObject().put("id", it.id).put("title", it.title).put("overview", it.overview).put("poster", it.poster).put("type", it.type).put("year", it.year)) }
    prefs.edit().putString(key, array.toString()).apply()
}

private fun loadAddons(prefs: android.content.SharedPreferences): List<AddonEntry> = runCatching {
    val array = JSONArray(prefs.getString("addons", "[]"))
    (0 until array.length()).mapNotNull { i -> array.optJSONObject(i)?.let { AddonEntry(it.optString("url"), it.optString("name"), it.optString("id"), it.optString("catalogs")) } }
}.getOrDefault(emptyList())

private fun saveAddons(prefs: android.content.SharedPreferences, list: List<AddonEntry>) {
    val array = JSONArray()
    list.forEach { array.put(JSONObject().put("url", it.url).put("name", it.name).put("id", it.addonId).put("catalogs", it.catalogs)) }
    prefs.edit().putString("addons", array.toString()).apply()
}


private fun cloudPluginKey(plugin: CloudPluginEntry): String =
    plugin.internalName.ifBlank { plugin.name }.trim().lowercase()

private fun loadCloudInstalled(prefs: android.content.SharedPreferences): Map<String, String> = runCatching {
    val json = JSONObject(prefs.getString("cloudstream_installed", "{}") ?: "{}")
    buildMap { val keys = json.keys(); while (keys.hasNext()) { val key = keys.next(); put(key, json.optString(key)) } }
}.getOrDefault(emptyMap())

private fun saveCloudInstalled(prefs: android.content.SharedPreferences, installed: Map<String, String>) {
    val json = JSONObject()
    installed.forEach { (key, version) -> json.put(key, version) }
    prefs.edit().putString("cloudstream_installed", json.toString()).apply()
}

private fun loadCloudRepos(prefs: android.content.SharedPreferences): List<CloudRepoEntry> = runCatching {
    val array = JSONArray(prefs.getString("cloudstream_repos", "[]"))
    (0 until array.length()).mapNotNull { i ->
        val obj = array.optJSONObject(i) ?: return@mapNotNull null
        val pluginArray = obj.optJSONArray("plugins") ?: JSONArray()
        val plugins = (0 until pluginArray.length()).mapNotNull { j ->
            val plugin = pluginArray.optJSONObject(j) ?: return@mapNotNull null
            CloudPluginEntry(
                name = plugin.optString("name"),
                internalName = plugin.optString("internalName"),
                version = plugin.optString("version"),
                description = plugin.optString("description"),
                tvTypes = plugin.optString("tvTypes"),
                authors = plugin.optString("authors"),
                pluginUrl = plugin.optString("pluginUrl")
            )
        }
        CloudRepoEntry(
            obj.optString("url"), obj.optString("name"), obj.optString("description"),
            obj.optInt("pluginCount"), plugins
        )
    }
}.getOrDefault(emptyList())

private fun saveCloudRepos(prefs: android.content.SharedPreferences, repos: List<CloudRepoEntry>) {
    val array = JSONArray()
    repos.forEach { repo ->
        val plugins = JSONArray().apply {
            repo.plugins.forEach { plugin ->
                put(JSONObject()
                    .put("name", plugin.name)
                    .put("internalName", plugin.internalName)
                    .put("version", plugin.version)
                    .put("description", plugin.description)
                    .put("tvTypes", plugin.tvTypes)
                    .put("authors", plugin.authors)
                    .put("pluginUrl", plugin.pluginUrl))
            }
        }
        array.put(JSONObject()
            .put("url", repo.url)
            .put("name", repo.name)
            .put("description", repo.description)
            .put("pluginCount", repo.pluginCount)
            .put("plugins", plugins))
    }
    prefs.edit().putString("cloudstream_repos", array.toString()).apply()
}
