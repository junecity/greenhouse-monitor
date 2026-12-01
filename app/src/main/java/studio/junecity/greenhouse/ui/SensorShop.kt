package studio.junecity.greenhouse.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import studio.junecity.greenhouse.cloud.CloudRuntime
import java.net.URI
import java.util.Date

internal data class ShopSensor(val name: String, val url: String, val image: String?, val price: String?, val asOf: Long,
                               val model: String? = null, val productName: String? = null)

private val shopClient = OkHttpClient.Builder().followRedirects(false).build()
private val amazonStores = "com ca com.mx com.br co.uk de fr it es nl se pl com.be ie in co.jp com.au sg ae sa com.tr eg co.za"
    .split(" ").flatMap { listOf("amazon.$it", "www.amazon.$it") }.toSet() + setOf("amzn.to", "a.co")

internal fun allowedShopLink(value: String): Boolean = runCatching {
    val uri = URI(value)
    uri.scheme == "https" && uri.rawAuthority.lowercase() in amazonStores
}.getOrDefault(false)

private suspend fun loadShop(): List<ShopSensor> = withContext(Dispatchers.IO) {
    val base = requireNotNull(CloudRuntime.configurationOrNull()).apiBaseUrl.trimEnd('/')
    val request = Request.Builder().url("$base/v1/affiliate-products").build()
    shopClient.newCall(request).execute().use { response ->
        check(response.isSuccessful)
        val items = JSONObject(response.body.string()).getJSONArray("products")
        buildList {
            for (i in 0 until items.length()) {
                val p = items.getJSONObject(i)
                val url = p.getString("url")
                if (allowedShopLink(url)) add(ShopSensor(p.getString("name").substringBefore('\n'), url,
                    if (p.isNull("image")) null else p.getString("image"),
                    if (p.isNull("price")) null else p.getString("price"), p.optLong("asOf") * 1000,
                    if (p.isNull("model")) null else p.getString("model"),
                    if (p.isNull("productName")) null else p.getString("productName")))
            }
        }
    }
}

private suspend fun loadPhoto(url: String): ImageBitmap? = withContext(Dispatchers.IO) {
    val uri = URI(url)
    if (uri.scheme != "https" || uri.rawAuthority !in setOf("m.media-amazon.com", "images-na.ssl-images-amazon.com",
            "images-eu.ssl-images-amazon.com", "images-fe.ssl-images-amazon.com")) return@withContext null
    shopClient.newCall(Request.Builder().url(url).build()).execute().use { response ->
        if (!response.isSuccessful) null else response.body.byteStream().use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
    }
}

@Composable
internal fun SensorShop() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var sensors by remember { mutableStateOf<List<ShopSensor>?>(null) }
    var error by remember { mutableStateOf(false) }
    var openError by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    LaunchedEffect(lifecycle, revision) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            do {
                sensors = null
                error = false
                try {
                    val current = loadShop()
                    sensors = current
                    val earliest = current.filter { it.asOf > 0 }.minOfOrNull { it.asOf + 3_600_000 }
                    delay(((earliest ?: Long.MAX_VALUE) - System.currentTimeMillis()).coerceIn(5_000, 300_000))
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    error = true
                    break
                }
            } while (true)
        }
    }
    ShopList(sensors, error, openError, { revision++ }) { item ->
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.url)).addCategory(Intent.CATEGORY_BROWSABLE))
            openError = false
        } catch (_: ActivityNotFoundException) { openError = true }
    }
}

@Composable
internal fun ShopList(sensors: List<ShopSensor>?, error: Boolean, openError: Boolean, retry: () -> Unit,
                      open: (ShopSensor) -> Unit) {
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Sensor shop", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 23.sp)
            Text("As an Amazon Associate I earn from qualifying purchases.", color = DashboardTokens.Muted, fontSize = 13.sp)
        }
        if (error) item {
            Text("Couldn’t load the sensor list.", color = DashboardTokens.White)
            PanelAction("Try again", action = retry)
        } else if (sensors == null) item { Text("Loading sensors…", color = DashboardTokens.Muted) }
        else if (sensors.isEmpty()) item { Text("There are no featured sensors yet.", color = DashboardTokens.Muted) }
        if (openError) item { Text("Install a browser or the Amazon app to open a product.", color = DashboardTokens.Amber) }
        items(sensors.orEmpty(), key = { it.url }) { sensor ->
            Row(Modifier.fillMaxWidth().background(DashboardTokens.PanelRaised, RoundedCornerShape(14.dp))
                .clickable(role = Role.Button, onClickLabel = "View on Amazon") { open(sensor) }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                var image by remember(sensor.image) { mutableStateOf<ImageBitmap?>(null) }
                LaunchedEffect(sensor.image) {
                    val source = sensor.image ?: return@LaunchedEffect
                    try {
                        image = loadPhoto(source)
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (failure: Exception) {
                        android.util.Log.d("SensorShop", "Product image unavailable", failure)
                    }
                }
                Box(Modifier.size(88.dp).background(if (image == null) DashboardTokens.Panel else Color.White, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center) {
                    val bitmap = image
                    if (bitmap == null) DashboardIconView(DashboardIcon.Thermometer, DashboardTokens.Amber, Modifier.size(32.dp))
                    else Image(bitmap, "${sensor.name} product photo", Modifier.fillMaxSize().padding(5.dp), contentScale = ContentScale.Fit)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(sensor.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    if (sensor.productName != null && sensor.productName != sensor.name) {
                        Text(sensor.productName, color = DashboardTokens.Muted, fontSize = 14.sp)
                    }
                    sensor.model?.let { Text("Model $it", color = DashboardTokens.Muted, fontSize = 14.sp) }
                    if (sensor.price != null && System.currentTimeMillis() < sensor.asOf + 3_600_000) {
                        Text(sensor.price, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text("As of ${DateFormat.format("MMM d, h:mm a", Date(sensor.asOf))}", color = DashboardTokens.Muted, fontSize = 12.sp)
                    }
                    Text("View on Amazon ↗", color = DashboardTokens.Amber, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (sensors.orEmpty().any { it.price != null }) item {
            Text("Prices and availability may change. The price and availability shown on Amazon at purchase apply.", color = DashboardTokens.Muted, fontSize = 12.sp)
        }
    }
}
