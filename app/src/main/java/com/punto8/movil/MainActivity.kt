package com.punto8.movil

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.ContentValues
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Bundle
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import java.io.ByteArrayOutputStream
import java.io.File
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Navy = Color(0xFF10213A)
private val Blue = Color(0xFF2563EB)
private val Orange = Color(0xFFF97316)
private val Canvas = Color(0xFFF3F6FB)
private val Ink = Color(0xFF142238)
private val Muted = Color(0xFF718096)
private val Green = Color(0xFF059669)
private val Red = Color(0xFFDC2626)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = Punto8Database(this)
        store.ensureAuthDefaults()
        store.seedDemoProducts()
        setContent { Punto8App(store) }
    }
}

data class Product(val id: Long, val sku: String, val name: String, val category: String, val price: Double, val cost: Double, val stock: Double, val minimum: Double, val barcode: String, val brand: String = "", val weight: String = "", val unit: String = "Pieza")
data class Sale(val id: Long, val ticket: String, val date: String, val total: Double, val payment: String, val status: String, val reference: String = "")
data class SaleItem(val name: String, val quantity: Double, val unitPrice: Double, val lineTotal: Double)
data class SaleDetail(val sale: Sale, val items: List<SaleItem>)
data class CartLine(val product: Product, val quantity: Int = 1) {
    val total: Double get() = product.price * quantity
}

/** Sesión recordada en el dispositivo. Si el usuario marca "Recordar", la app entra directo. */
class SessionPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("punto8_session", Context.MODE_PRIVATE)
    fun currentUser(): String? = if (prefs.getBoolean("logged", false)) prefs.getString("user", null) else null
    fun rememberedUser(): String = prefs.getString("remembered_user", "") ?: ""
    fun save(user: String, remember: Boolean) {
        prefs.edit().putBoolean("logged", true).putString("user", user)
            .putString("remembered_user", if (remember) user else "").apply()
    }
    fun clear() { prefs.edit().clear().apply() }
}

private fun hashPassword(password: String): String =
    MessageDigest.getInstance("SHA-256").digest(password.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

/** Impresión térmica por Bluetooth (perfil SPP, UUID clásico de impresoras térmicas). */
object BluetoothPrinter {
    private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    fun adapter(): BluetoothAdapter? = BluetoothAdapter.getDefaultAdapter()
    fun hasConnectPermission(context: Context): Boolean {
        // En Android 11 o anterior no existe BLUETOOTH_CONNECT: el permiso clásico es normal (se concede al instalar).
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    }
    /** Permisos que se deben solicitar al buscar (Android 12+). En versiones anteriores no se pide nada: ya vienen concedidos. */
    fun requiredPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN) else emptyArray()
    fun bondedPrinters(context: Context): List<BluetoothDevice> {
        if (!hasConnectPermission(context)) return emptyList()
        val adapter = adapter() ?: return emptyList()
        return try {
            adapter.bondedDevices?.toList()?.filter { it.name?.contains("print", true) == true || it.name?.contains("pos", true) == true || it.name?.contains("térm", true) == true || it.name?.contains("term", true) == true || it.name?.contains("bt-", true) == true } ?: emptyList()
        } catch (e: SecurityException) { emptyList() }
    }
    fun allBonded(context: Context): List<BluetoothDevice> {
        if (!hasConnectPermission(context)) return emptyList()
        return try { adapter()?.bondedDevices?.toList() ?: emptyList() } catch (e: SecurityException) { emptyList() }
    }
    /** Envía el texto a la impresora. Debe llamarse fuera del hilo principal. */
    fun print(context: Context, address: String, text: String): Result<String> =
        printBytes(context, address, text.toByteArray(Charsets.UTF_8))
    /** Envía bytes crudos ESC/POS (logo raster + texto). Debe llamarse fuera del hilo principal. */
    fun printBytes(context: Context, address: String, data: ByteArray): Result<String> {
        if (address.isBlank()) return Result.failure(IllegalStateException("No hay impresora configurada."))
        if (!hasConnectPermission(context)) return Result.failure(SecurityException("Falta el permiso de Bluetooth."))
        val device = adapter()?.getRemoteDevice(address) ?: return Result.failure(IllegalStateException("Bluetooth no disponible."))
        var socket: BluetoothSocket? = null
        return try {
            socket = device.createRfcommSocketToServiceRecord(SPP_UUID)
            socket.connect()
            socket.outputStream.use { out ->
                out.write(data)
                out.write(byteArrayOf(0x1D, 0x56, 0x42, 0x00)) // corte de papel
                out.flush()
            }
            Result.success("Ticket enviado a la impresora.")
        } catch (e: IOException) {
            Result.failure(IllegalStateException("No se pudo conectar con la impresora: ${e.message}"))
        } finally { try { socket?.close() } catch (_: Exception) { } }
    }
}

class Punto8Database(context: Context) : SQLiteOpenHelper(context, "punto8_movil.db", null, 3) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE products(id INTEGER PRIMARY KEY AUTOINCREMENT, sku TEXT UNIQUE NOT NULL, barcode TEXT, name TEXT NOT NULL, category TEXT NOT NULL DEFAULT 'General', price REAL NOT NULL, cost REAL NOT NULL DEFAULT 0, stock REAL NOT NULL DEFAULT 0, minimum REAL NOT NULL DEFAULT 0, active INTEGER NOT NULL DEFAULT 1, brand TEXT NOT NULL DEFAULT '', weight TEXT NOT NULL DEFAULT '', unit TEXT NOT NULL DEFAULT 'Pieza')")
        db.execSQL("CREATE TABLE sales(id INTEGER PRIMARY KEY AUTOINCREMENT, ticket TEXT UNIQUE NOT NULL, created_at TEXT NOT NULL, subtotal REAL NOT NULL, discount REAL NOT NULL, tax REAL NOT NULL, total REAL NOT NULL, payment TEXT NOT NULL, received REAL NOT NULL, change_due REAL NOT NULL, status TEXT NOT NULL DEFAULT 'Completada', reference TEXT NOT NULL DEFAULT '')")
        db.execSQL("CREATE TABLE sale_items(id INTEGER PRIMARY KEY AUTOINCREMENT, sale_id INTEGER NOT NULL, product_id INTEGER NOT NULL, sku TEXT, name TEXT, quantity REAL, unit_price REAL, line_total REAL)")
        db.execSQL("CREATE TABLE stock_movements(id INTEGER PRIMARY KEY AUTOINCREMENT, created_at TEXT, product_id INTEGER, movement_type TEXT, quantity REAL, notes TEXT)")
        db.execSQL("CREATE TABLE cash_sessions(id INTEGER PRIMARY KEY AUTOINCREMENT, opened_at TEXT, opening_amount REAL, status TEXT, closing_amount REAL DEFAULT 0, expected_amount REAL DEFAULT 0, difference REAL DEFAULT 0)")
        db.execSQL("CREATE TABLE cash_movements(id INTEGER PRIMARY KEY AUTOINCREMENT, session_id INTEGER, created_at TEXT, movement_type TEXT, amount REAL, description TEXT)")
        db.execSQL("CREATE TABLE app_settings(key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        db.execSQL("INSERT INTO app_settings(key,value) VALUES('business_name','Mi negocio'),('currency','MXN')")
        // Usuario inicial del dispositivo. No se muestra en la interfaz.
        db.execSQL("INSERT INTO app_settings(key,value) VALUES('auth_user','nato')")
        db.execSQL("INSERT INTO app_settings(key,value) VALUES('auth_pass_hash','${hashPassword("1208")}')")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // V2: folio opcional de transferencia o tarjeta. V1.0.4 y anteriores no lo tenían.
        if (oldVersion < 2) runCatching { db.execSQL("ALTER TABLE sales ADD COLUMN reference TEXT NOT NULL DEFAULT ''") }
        // V3: marca, peso y unidad de cada producto.
        if (oldVersion < 3) {
            runCatching { db.execSQL("ALTER TABLE products ADD COLUMN brand TEXT NOT NULL DEFAULT ''") }
            runCatching { db.execSQL("ALTER TABLE products ADD COLUMN weight TEXT NOT NULL DEFAULT ''") }
            runCatching { db.execSQL("ALTER TABLE products ADD COLUMN unit TEXT NOT NULL DEFAULT 'Pieza'") }
        }
    }
    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        // Defensa: instalaciones V1.x ya existentes pasan onUpgrade, pero si la columna faltara por alguna migración rota, se agrega sin borrar datos.
        val cols = mutableListOf<String>()
        runCatching { db.rawQuery("PRAGMA table_info(sales)", null).use { while (it.moveToNext()) cols.add(it.getString(1)) } }
        if (cols.isNotEmpty() && "reference" !in cols) runCatching { db.execSQL("ALTER TABLE sales ADD COLUMN reference TEXT NOT NULL DEFAULT ''") }
        val pcols = mutableListOf<String>()
        runCatching { db.rawQuery("PRAGMA table_info(products)", null).use { while (it.moveToNext()) pcols.add(it.getString(1)) } }
        if (pcols.isNotEmpty()) {
            if ("brand" !in pcols) runCatching { db.execSQL("ALTER TABLE products ADD COLUMN brand TEXT NOT NULL DEFAULT ''") }
            if ("weight" !in pcols) runCatching { db.execSQL("ALTER TABLE products ADD COLUMN weight TEXT NOT NULL DEFAULT ''") }
            if ("unit" !in pcols) runCatching { db.execSQL("ALTER TABLE products ADD COLUMN unit TEXT NOT NULL DEFAULT 'Pieza'") }
        }
    }

    fun products(term: String = ""): List<Product> {
        val out = mutableListOf<Product>()
        val c = readableDatabase.rawQuery("SELECT id,sku,name,category,price,cost,stock,minimum,COALESCE(barcode,''),COALESCE(brand,''),COALESCE(weight,''),COALESCE(unit,'Pieza') FROM products WHERE active=1 AND (name LIKE ? OR sku LIKE ? OR barcode LIKE ? OR brand LIKE ?) ORDER BY name", arrayOf("%$term%", "%$term%", "%$term%", "%$term%"))
        c.use { while (it.moveToNext()) out.add(Product(it.getLong(0),it.getString(1),it.getString(2),it.getString(3),it.getDouble(4),it.getDouble(5),it.getDouble(6),it.getDouble(7),it.getString(8),it.getString(9),it.getString(10),it.getString(11))) }
        return out
    }
    fun addProduct(sku: String, name: String, category: String, price: Double, cost: Double, stock: Double, minimum: Double, barcode: String = "", brand: String = "", weight: String = "", unit: String = "Pieza") {
        require(sku.isNotBlank() && name.isNotBlank()) { "SKU y nombre son obligatorios." }
        require(price >= 0 && cost >= 0 && stock >= 0 && minimum >= 0) { "Los importes y existencias no pueden ser negativos." }
        val cv = ContentValues().apply { put("sku",sku.trim()); put("name",name.trim()); put("category",category.trim().ifBlank{"General"}); put("price",price); put("cost",cost); put("stock",stock); put("minimum",minimum); put("barcode",barcode.trim()); put("brand",brand.trim()); put("weight",weight.trim()); put("unit",unit.trim().ifBlank{"Pieza"}) }
        writableDatabase.insertOrThrow("products",null,cv)
    }
    fun updateProduct(id: Long, sku: String, name: String, category: String, brand: String, weight: String, unit: String, price: Double, cost: Double, stock: Double, minimum: Double, barcode: String) {
        require(sku.isNotBlank() && name.isNotBlank()) { "SKU y nombre son obligatorios." }
        require(price >= 0 && cost >= 0 && stock >= 0 && minimum >= 0) { "Los importes y existencias no pueden ser negativos." }
        val cv = ContentValues().apply { put("sku",sku.trim()); put("name",name.trim()); put("category",category.trim().ifBlank{"General"}); put("brand",brand.trim()); put("weight",weight.trim()); put("unit",unit.trim().ifBlank{"Pieza"}); put("price",price); put("cost",cost); put("stock",stock); put("minimum",minimum); put("barcode",barcode.trim()) }
        writableDatabase.update("products",cv,"id=?",arrayOf(id.toString()))
    }
    fun deleteProduct(id: Long) {
        writableDatabase.delete("products","id=?",arrayOf(id.toString()))
    }
    fun resetAllData() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("sale_items", null, null)
            db.delete("sales", null, null)
            db.delete("stock_movements", null, null)
            db.delete("cash_movements", null, null)
            db.delete("cash_sessions", null, null)
            db.delete("products", null, null)
            db.delete("app_settings", null, null)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        saveSetting("business_name", "Mi negocio")
        saveSetting("currency", "MXN")
        saveSetting("printer_width_mm", "58")
        saveSetting("auth_user", "nato")
        saveSetting("auth_pass_hash", hashPassword("1208"))
    }
    fun checkout(lines: List<CartLine>, payment: String, received: Double, discount: Double = 0.0, reference: String = ""): Pair<String,Double> {
        require(lines.isNotEmpty()) { "Agrega productos a la venta." }
        val subtotal = lines.sumOf { it.total }
        require(discount in 0.0..subtotal) { "Descuento inválido." }
        val total = subtotal - discount
        require(payment != "Efectivo" || received >= total) { "El efectivo recibido no cubre el total." }
        val db = writableDatabase
        db.beginTransaction()
        try {
            lines.forEach { line ->
                val c = db.rawQuery("SELECT stock FROM products WHERE id=? AND active=1", arrayOf(line.product.id.toString()))
                val stock = c.use { if (it.moveToFirst()) it.getDouble(0) else -1.0 }
                require(stock >= line.quantity) { "Existencia insuficiente: ${line.product.name}" }
            }
            val ticket = "P8-" + SimpleDateFormat("yyMMdd-HHmmss-SSS", Locale.US).format(Date())
            val cv = ContentValues().apply {
                put("ticket",ticket); put("created_at",now()); put("subtotal",subtotal); put("discount",discount); put("tax",0.0)
                put("total",total); put("payment",payment); put("received",if(payment=="Efectivo") received else total)
                put("change_due",if(payment=="Efectivo") received-total else 0.0); put("status","Completada"); put("reference", reference.trim().take(80))
            }
            val saleId = db.insertOrThrow("sales",null,cv)
            lines.forEach { line ->
                val item = ContentValues().apply {
                    put("sale_id",saleId); put("product_id",line.product.id); put("sku",line.product.sku); put("name",line.product.name)
                    put("quantity",line.quantity); put("unit_price",line.product.price); put("line_total",line.total)
                }
                db.insertOrThrow("sale_items",null,item)
                db.execSQL("UPDATE products SET stock=stock-? WHERE id=?", arrayOf(line.quantity,line.product.id))
                val movement = ContentValues().apply { put("created_at",now()); put("product_id",line.product.id); put("movement_type","Venta"); put("quantity",-line.quantity); put("notes",ticket) }
                db.insert("stock_movements",null,movement)
            }
            val cash = db.rawQuery("SELECT id FROM cash_sessions WHERE status='Abierta' ORDER BY id DESC LIMIT 1",null)
            val cashId = cash.use { if(it.moveToFirst()) it.getLong(0) else null }
            if (cashId != null && payment == "Efectivo") {
                val mv = ContentValues().apply { put("session_id",cashId); put("created_at",now()); put("movement_type","Venta"); put("amount",total); put("description",ticket) }
                db.insert("cash_movements",null,mv)
            }
            db.setTransactionSuccessful()
            return ticket to (if(payment=="Efectivo") received-total else 0.0)
        } finally { db.endTransaction() }
    }
    fun sales(): List<Sale> {
        val out=mutableListOf<Sale>()
        readableDatabase.rawQuery("SELECT id,ticket,created_at,total,payment,status,COALESCE(reference,'') FROM sales ORDER BY id DESC LIMIT 200",null).use {
            while(it.moveToNext()) out.add(Sale(it.getLong(0),it.getString(1),it.getString(2),it.getDouble(3),it.getString(4),it.getString(5),it.getString(6)))
        }
        return out
    }
    fun openCash(amount: Double) {
        require(amount >= 0) { "El fondo inicial no puede ser negativo." }
        require(readableDatabase.rawQuery("SELECT id FROM cash_sessions WHERE status='Abierta' LIMIT 1",null).use { !it.moveToFirst() }) { "Ya existe una caja abierta." }
        val cv=ContentValues().apply { put("opened_at",now()); put("opening_amount",amount); put("status","Abierta") }
        writableDatabase.insertOrThrow("cash_sessions",null,cv)
    }
    fun cashState(): Pair<Boolean,Double> {
        val c=readableDatabase.rawQuery("SELECT id,opening_amount FROM cash_sessions WHERE status='Abierta' ORDER BY id DESC LIMIT 1",null)
        c.use {
            if(!it.moveToFirst()) return false to 0.0
            val id=it.getLong(0); val opening=it.getDouble(1)
            val moves=readableDatabase.rawQuery("SELECT movement_type,amount FROM cash_movements WHERE session_id=?",arrayOf(id.toString()))
            var total=opening
            moves.use { m -> while(m.moveToNext()) total += if(m.getString(0) in listOf("Venta","Entrada")) m.getDouble(1) else -m.getDouble(1) }
            return true to total
        }
    }
    fun closeCash(counted: Double): Double {
        val db=writableDatabase
        val c=db.rawQuery("SELECT id,opening_amount FROM cash_sessions WHERE status='Abierta' ORDER BY id DESC LIMIT 1",null)
        val row=c.use { if(it.moveToFirst()) it.getLong(0) to it.getDouble(1) else null } ?: error("No hay caja abierta.")
        val moves=db.rawQuery("SELECT movement_type,amount FROM cash_movements WHERE session_id=?",arrayOf(row.first.toString()))
        var expected=row.second
        moves.use { m -> while(m.moveToNext()) expected += if(m.getString(0) in listOf("Venta","Entrada")) m.getDouble(1) else -m.getDouble(1) }
        val diff=counted-expected
        val cv=ContentValues().apply { put("status","Cerrada"); put("closing_amount",counted); put("expected_amount",expected); put("difference",diff) }
        db.update("cash_sessions",cv,"id=?",arrayOf(row.first.toString()))
        return diff
    }
    fun lowStockCount(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM products WHERE active=1 AND stock<=minimum",null).use { if(it.moveToFirst()) it.getInt(0) else 0 }
    fun productCount(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM products WHERE active=1",null).use { if(it.moveToFirst()) it.getInt(0) else 0 }
    fun todaySales(): Double {
        val day=SimpleDateFormat("yyyy-MM-dd",Locale.US).format(Date())
        return readableDatabase.rawQuery("SELECT COALESCE(SUM(total),0) FROM sales WHERE substr(created_at,1,10)=? AND status='Completada'",arrayOf(day)).use { if(it.moveToFirst()) it.getDouble(0) else 0.0 }
    }
    fun addStock(id: Long, quantity: Double) {
        require(quantity > 0) { "La cantidad debe ser mayor a cero." }
        writableDatabase.execSQL("UPDATE products SET stock=stock+? WHERE id=?",arrayOf(quantity,id))
        val cv=ContentValues().apply { put("created_at",now()); put("product_id",id); put("movement_type","Entrada"); put("quantity",quantity); put("notes","Entrada manual") }
        writableDatabase.insert("stock_movements",null,cv)
    }
    fun ensureAuthDefaults() {
        if (setting("auth_user").isBlank()) saveSetting("auth_user", "nato")
        if (setting("auth_pass_hash").isBlank()) saveSetting("auth_pass_hash", hashPassword("1208"))
    }
    fun authUser(): String { ensureAuthDefaults(); return setting("auth_user","nato").ifBlank { "nato" } }
    fun verifyLogin(user: String, password: String): Boolean {
        ensureAuthDefaults()
        return user.trim().equals(authUser(), ignoreCase = true) && hashPassword(password) == setting("auth_pass_hash")
    }
    fun changeCredentials(newUser: String, newPassword: String) {
        require(newUser.isNotBlank()) { "El usuario no puede estar vacío." }
        require(newPassword.length >= 4) { "La contraseña debe tener mínimo 4 caracteres." }
        saveSetting("auth_user", newUser.trim())
        saveSetting("auth_pass_hash", hashPassword(newPassword))
    }
    /** Productos de demostración para probar ventas, stock y caja. Solo si el catálogo está vacío. */
    fun seedDemoProducts(): Int {
        if (productCount() > 0) return 0
        val demo = listOf(
            // sku, nombre, categoría, precio, costo, stock, mínimo, código de barras
            arrayOf("DEM001","Coca-Cola 600 ml","Bebidas","18.00","13.50","48","10","7501055300016"),
            arrayOf("DEM002","Sabritas sal 45 g","Botanas","17.50","12.00","36","8","7501005400023"),
            arrayOf("DEM003","Pan Bimbo grande","Panadería","46.00","34.00","12","3","7501040000038"),
            arrayOf("DEM004","Leche Lala 1 L","Lácteos","32.00","26.50","20","5","7501005400047"),
            arrayOf("DEM005","Huevo blanco 12 pzas","Lácteos","58.00","44.00","6","4","7501234500052"),
            arrayOf("DEM006","Arroz SOS 1 kg","Abarrotes","28.50","21.00","18","5","7501020300069"),
            arrayOf("DEM007","Jabón Dove 135 g","Limpieza","24.00","17.00","2","4","7502110100074"),
            arrayOf("DEM008","Café soluble 200 g","Abarrotes","89.00","66.00","9","3","7501005400085")
        )
        val db = writableDatabase
        db.beginTransaction()
        try {
            demo.forEach { r ->
                val cv = ContentValues().apply {
                    put("sku", r[0]); put("name", r[1]); put("category", r[2])
                    put("price", r[3].toDouble()); put("cost", r[4].toDouble())
                    put("stock", r[5].toDouble()); put("minimum", r[6].toDouble()); put("barcode", r[7])
                }
                db.insertOrThrow("products", null, cv)
            }
            db.setTransactionSuccessful()
            saveSetting("demo_seeded", "1")
            return demo.size
        } finally { db.endTransaction() }
    }
    fun saleDetailById(id: Long): SaleDetail? {
        val c = readableDatabase.rawQuery("SELECT id,ticket,created_at,total,payment,status,COALESCE(reference,'') FROM sales WHERE id=?", arrayOf(id.toString()))
        val sale = c.use { if (it.moveToFirst()) Sale(it.getLong(0),it.getString(1),it.getString(2),it.getDouble(3),it.getString(4),it.getString(5),it.getString(6)) else null } ?: return null
        return saleDetail(sale)
    }
    fun saleDetailByTicket(ticket: String): SaleDetail? {
        val c = readableDatabase.rawQuery("SELECT id,ticket,created_at,total,payment,status,COALESCE(reference,'') FROM sales WHERE ticket=?", arrayOf(ticket))
        val sale = c.use { if (it.moveToFirst()) Sale(it.getLong(0),it.getString(1),it.getString(2),it.getDouble(3),it.getString(4),it.getString(5),it.getString(6)) else null } ?: return null
        return saleDetail(sale)
    }
    private fun saleDetail(sale: Sale): SaleDetail {
        val items = mutableListOf<SaleItem>()
        readableDatabase.rawQuery("SELECT COALESCE(name,''),COALESCE(quantity,0),COALESCE(unit_price,0),COALESCE(line_total,0) FROM sale_items WHERE sale_id=? ORDER BY id", arrayOf(sale.id.toString())).use {
            while (it.moveToNext()) items.add(SaleItem(it.getString(0), it.getDouble(1), it.getDouble(2), it.getDouble(3)))
        }
        return SaleDetail(sale, items)
    }
    fun printerAddress(): String = setting("printer_address")
    fun savePrinterAddress(address: String) = saveSetting("printer_address", address)
    fun setting(key:String, fallback:String=""):String = readableDatabase.rawQuery("SELECT value FROM app_settings WHERE key=?",arrayOf(key)).use { if(it.moveToFirst()) it.getString(0) else fallback }
    fun saveSetting(key:String,value:String) { val cv=ContentValues().apply { put("key",key); put("value",value) }; writableDatabase.insertWithOnConflict("app_settings",null,cv,SQLiteDatabase.CONFLICT_REPLACE) }
    private fun now()=SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss",Locale.US).format(Date())
}

/** Ancho de impresora elegido: 58 mm (32 caracteres) o 80 mm (48 caracteres). Por defecto 58 mm. */
private fun printerWidthMm(db: Punto8Database): Int = if (db.setting("printer_width_mm", "58") == "80") 80 else 58
private fun receiptChars(widthMm: Int): Int = if (widthMm >= 80) 48 else 32

private fun receiptText(db: Punto8Database, detail: SaleDetail, widthMm: Int = printerWidthMm(db)): String {
    val s = detail.sale
    val chars = receiptChars(widthMm)
    val sb = StringBuilder()
    fun line(text: String = "") { sb.append(text).append(10.toChar()) }
    fun center(text: String) { line(text.take(chars).padStart((chars + text.take(chars).length) / 2).padEnd(chars)) }
    fun wrapped(text: String) {
        // Corta el texto largo en líneas del ancho del ticket para que no se pierda al imprimir.
        var rest = text.trim()
        while (rest.isNotEmpty()) {
            if (rest.length <= chars) { center(rest); break }
            var cut = rest.lastIndexOf(' ', chars)
            if (cut <= 0) cut = chars
            center(rest.substring(0, cut).trim())
            rest = rest.substring(cut).trim()
        }
    }
    center(db.setting("business_name", "Mi negocio").uppercase())
    val address = db.setting("business_address")
    if (address.isNotBlank()) wrapped(address)
    val phone = db.setting("business_phone")
    if (phone.isNotBlank()) center("Tel. $phone".take(chars))
    val whatsapp = db.setting("business_whatsapp")
    if (whatsapp.isNotBlank()) center("WhatsApp $whatsapp".take(chars))
    val sep = "-".repeat(chars)
    line(sep)
    line("Ticket : ${s.ticket}")
    line("Fecha  : ${db.dateLabel(s.date)}")
    line("Pago   : ${s.payment}")
    if (s.reference.isNotBlank()) line("Folio  : ${s.reference.take(chars - 8)}")
    line(sep)
    detail.items.forEach { item ->
        line("${item.name.take(chars - 10)}")
        line("  ${item.quantity.toInt()} x ${money(item.unitPrice)}".padEnd(chars - 12) + money(item.lineTotal))
    }
    line(sep)
    line("TOTAL".padEnd(chars - 12) + money(s.total))
    line("Estado : ${s.status}")
    line("")
    val msg = db.setting("ticket_message")
    if (msg.isNotBlank()) { wrapped(msg); line("") }
    center("Gracias por su compra")
    val footer = db.setting("ticket_footer")
    if (footer.isNotBlank()) wrapped(footer)
    return sb.toString()
}

/** Archivo del logo del negocio (PNG reducido) en almacenamiento interno. */
private fun logoFile(context: Context): File = File(context.filesDir, "business_logo.png")
private fun loadLogoBitmap(context: Context): Bitmap? {
    val f = logoFile(context); if (!f.exists()) return null
    return try { BitmapFactory.decodeFile(f.absolutePath) } catch (_: Exception) { null }
}
/** Guarda el logo reducido a máx. 384 px de ancho (ancho típico térmico 58 mm: 384 pts, 80 mm: 576 pts) como PNG. */
private fun saveLogoBitmap(context: Context, bitmap: Bitmap): Bitmap {
    val targetW = 384
    val scaled = if (bitmap.width > targetW) Bitmap.createScaledBitmap(bitmap, targetW, (bitmap.height.toFloat() * targetW / bitmap.width).toInt().coerceAtLeast(1), true) else bitmap
    val out = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
    logoFile(context).writeBytes(out.toByteArray())
    return scaled
}
private fun deleteLogo(context: Context) { runCatching { logoFile(context).delete() } }

/** Convierte el logo a raster ESC/POS GS v 0 (1D 76 30 00), blanco y negro, al ancho de la impresora: 58 mm = 384 pts, 80 mm = 576 pts. */
private fun logoRasterBytes(bitmap: Bitmap?, widthMm: Int = 58): ByteArray {
    if (bitmap == null || bitmap.width == 0 || bitmap.height == 0) return ByteArray(0)
    val inkThreshold = 200
    val targetW = if (widthMm >= 80) 576 else 384
    val scaled = if (bitmap.width != targetW) Bitmap.createScaledBitmap(bitmap, targetW, (bitmap.height.toFloat() * targetW / bitmap.width).toInt().coerceAtLeast(1), true) else bitmap
    val w = scaled.width; val h = scaled.height
    val bytesPerRow = (w + 7) / 8
    val pixels = IntArray(w * h); scaled.getPixels(pixels, 0, w, 0, 0, w, h)
    val out = ByteArrayOutputStream()
    out.write(byteArrayOf(0x1D, 0x76, 0x30, 0x00, (bytesPerRow and 0xFF).toByte(), ((bytesPerRow shr 8) and 0xFF).toByte(), (h and 0xFF).toByte(), ((h shr 8) and 0xFF).toByte()))
    for (y in 0 until h) {
        var byte = 0; var bit = 0
        for (x in 0 until w) {
            val p = pixels[y * w + x]
            val a = android.graphics.Color.alpha(p)
            val r = android.graphics.Color.red(p); val g = android.graphics.Color.green(p); val b = android.graphics.Color.blue(p)
            val lum = 0.299 * r + 0.587 * g + 0.114 * b
            if (a > 30 && lum < inkThreshold) byte = byte or (0x80 shr bit)
            bit++
            if (bit == 8) { out.write(byte); byte = 0; bit = 0 }
        }
        if (bit > 0) out.write(byte)
    }
    out.write(10)
    return out.toByteArray()
}

private fun printInBackground(context: Context, db: Punto8Database, detail: SaleDetail, onResult: (String) -> Unit) {
    val address = db.printerAddress()
    if (address.isBlank()) { onResult("Configura una impresora Bluetooth en Configuración."); return }
    val text = receiptText(db, detail)
    val widthMm = printerWidthMm(db)
    Thread {
        val logo = loadLogoBitmap(context.applicationContext)
        val data = logoRasterBytes(logo, widthMm) + text.toByteArray(Charsets.UTF_8)
        val result = BluetoothPrinter.printBytes(context, address, data)
        onResult(result.getOrElse { it.message ?: "No se pudo imprimir." })
    }.start()
}

private fun money(value: Double): String = NumberFormat.getCurrencyInstance(Locale("es","MX")).format(value)
private fun Punto8Database.dateLabel(value:String):String = value.replace("T"," · ").take(16)

@Composable
private fun Punto8App(db: Punto8Database) {
    val context = LocalContext.current
    val session = remember { SessionPrefs(context) }
    var currentUser by remember { mutableStateOf<String?>(session.currentUser()) }
    var tab by remember { mutableStateOf("Inicio") }
    var refresh by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) { message?.let { snackbar.showSnackbar(it); message = null } }

    // Punto de entrada: sin sesión se muestra el acceso. Con "Recordar", entra directo.
    if (currentUser == null) {
        MaterialTheme(colorScheme = lightColorScheme(primary = Blue, secondary = Orange, background = Canvas, surface = Color.White, onSurface = Ink)) {
            LoginScreen(db, session) { user -> currentUser = user }
        }
        return
    }
    val user = currentUser!!

    BackHandler(enabled = tab != "Inicio") { tab = "Inicio" }

    MaterialTheme(colorScheme = lightColorScheme(primary = Blue, secondary = Orange, background = Canvas, surface = Color.White, onSurface = Ink)) {
        Scaffold(
            containerColor = Canvas,
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                Surface(color = Color.White, shadowElevation = 2.dp) {
                    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(color = Orange, shape = RoundedCornerShape(11.dp)) { Text("P8", color = Color.White, fontWeight = FontWeight.Black, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) { Text("PUNTO8", fontWeight = FontWeight.Black, color = Navy, fontSize = 16.sp, letterSpacing = 1.2.sp); Text("Punto de venta móvil", fontSize = 11.sp, color = Muted) }
                        IconButton(onClick = { session.clear(); currentUser = null; tab = "Inicio" }) { Icon(Icons.Default.Logout, "Cerrar sesión", tint = Red) }
                    }
                }
            },
            bottomBar = {
                NavigationBar(containerColor = Color.White, tonalElevation = 8.dp) {
                    listOf("Inicio", "Vender", "Productos", "Caja", "Más").forEach { item ->
                        val icon = when (item) { "Inicio" -> Icons.Default.Home; "Vender" -> Icons.Default.PointOfSale; "Productos" -> Icons.Default.Inventory2; "Caja" -> Icons.Default.AccountBalanceWallet; else -> Icons.Default.Menu }
                        NavigationBarItem(selected = tab == item, onClick = { tab = item }, icon = { Icon(icon, null) }, label = { Text(item, maxLines = 1) })
                    }
                }
            }
        ) { padding ->
            AnimatedContent(tab, modifier = Modifier.padding(padding), transitionSpec = {
                (fadeIn(tween(durationMillis = 180, easing = CubicBezierEasing(0.23f, 1f, 0.32f, 1f))) togetherWith fadeOut(tween(durationMillis = 120)))
            }, label = "punto8-tabs") { current ->
                when (current) {
                    "Inicio" -> DashboardScreen(db, refresh, { tab = "Vender" }, { tab = "Productos" })
                    "Vender" -> SalesScreen(db, refresh, { refresh++ }, { message = it })
                    "Productos" -> ProductsScreen(db, refresh, { refresh++ }, { message = it })
                    "Caja" -> CashScreen(db, refresh, { refresh++ }, { message = it })
                    "Historial" -> SalesHistoryScreen(db, { message = it })
                    "Configuración" -> SettingsScreen(db, user, { refresh++ }, { message = it }, { session.clear(); currentUser = null })
                    else -> MoreScreen(db, { tab = it }, { refresh++ }, { message = it })
                }
            }
        }
    }
}

@Composable
private fun LoginScreen(db: Punto8Database, session: SessionPrefs, onLogin: (String) -> Unit) {
    var user by remember { mutableStateOf(session.rememberedUser()) }
    var password by remember { mutableStateOf("") }
    var remember by remember { mutableStateOf(session.rememberedUser().isNotBlank()) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().background(Canvas).padding(horizontal = 24.dp), verticalArrangement = Arrangement.Center) {
        Surface(color = Orange, shape = RoundedCornerShape(18.dp)) { Text("P8", color = Color.White, fontWeight = FontWeight.Black, fontSize = 28.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 13.dp)) }
        Spacer(Modifier.height(18.dp))
        Text("Punto8 Móvil", fontSize = 30.sp, fontWeight = FontWeight.Black, color = Navy)
        Text("Inicia sesión para comenzar tu turno", color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(22.dp))
        OutlinedTextField(user, { user = it; error = null }, modifier = Modifier.fillMaxWidth(), label = { Text("Usuario") }, leadingIcon = { Icon(Icons.Default.Person, null) }, singleLine = true, shape = RoundedCornerShape(15.dp),
            isError = error != null)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(password, { password = it; error = null }, modifier = Modifier.fillMaxWidth(), label = { Text("Contraseña") }, leadingIcon = { Icon(Icons.Default.Lock, null) }, singleLine = true, shape = RoundedCornerShape(15.dp),
            visualTransformation = PasswordVisualTransformation(), isError = error != null)
        if (error != null) Text(error!!, color = Red, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
            Checkbox(checked = remember, onCheckedChange = { remember = it })
            Text("Recordar usuario", color = Ink, fontSize = 13.sp)
        }
        Button(onClick = {
            if (db.verifyLogin(user, password)) {
                session.save(user.trim(), remember)
                onLogin(user.trim())
            } else error = "Usuario o contraseña incorrectos."
        }, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(15.dp), colors = ButtonDefaults.buttonColors(containerColor = Orange)) {
            Text("Entrar", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
        }
        Spacer(Modifier.height(14.dp))
        Text("Punto8 Móvil · V1.0.9", color = Muted, fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}

@Composable
private fun ScreenHeader(title:String,subtitle:String) {
    Column(Modifier.fillMaxWidth().padding(bottom=18.dp)) {
        Text(title,fontSize=27.sp,fontWeight=FontWeight.Black,color=Navy)
        Text(subtitle,fontSize=13.sp,color=Muted)
    }
}
@Composable
private fun SurfaceCard(modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit) {
    Card(modifier=modifier,shape=RoundedCornerShape(22.dp),colors=CardDefaults.cardColors(containerColor=Color.White),elevation=CardDefaults.cardElevation(defaultElevation=2.dp),content=content)
}
@Composable
private fun DashboardScreen(db:Punto8Database,refresh:Int,onSell:()->Unit,onProducts:()->Unit) {
    val name=db.setting("business_name","Mi negocio")
    val sales=db.todaySales(); val count=db.productCount(); val low=db.lowStockCount(); val cash=db.cashState()
    LazyColumn(Modifier.fillMaxSize().padding(horizontal=18.dp),contentPadding=PaddingValues(top=20.dp,bottom=28.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        item {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text("PUNTO8",fontSize=13.sp,fontWeight=FontWeight.ExtraBold,color=Orange,letterSpacing=2.sp); Text("Hola, ${db.authUser()}",fontSize=25.sp,fontWeight=FontWeight.Black,color=Navy,maxLines=1,overflow=TextOverflow.Ellipsis); Text(name,color=Muted,fontSize=13.sp) }
                Surface(shape=RoundedCornerShape(16.dp),color=Color.White) { Icon(Icons.Default.Storefront,null,Modifier.padding(13.dp).size(25.dp),tint=Blue) }
            }
        }
        item {
            SurfaceCard(Modifier.fillMaxWidth()) {
                Column(Modifier.background(Brush.linearGradient(listOf(Navy,Color(0xFF234B7D)))).padding(20.dp)) {
                    Text("VENTAS DE HOY",color=Color.White.copy(alpha=.72f),fontSize=11.sp,fontWeight=FontWeight.Bold,letterSpacing=1.5.sp)
                    Text(money(sales),color=Color.White,fontSize=32.sp,fontWeight=FontWeight.Black)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick=onSell,colors=ButtonDefaults.buttonColors(containerColor=Orange,contentColor=Color.White),shape=RoundedCornerShape(14.dp)) { Icon(Icons.Default.AddShoppingCart,null); Spacer(Modifier.width(8.dp)); Text("Nueva venta",fontWeight=FontWeight.Bold) }
                }
            }
        }
        item {
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                MetricCard("Productos",count.toString(),Icons.Default.Inventory2,Blue,Modifier.weight(1f))
                MetricCard("Stock bajo",low.toString(),Icons.Default.Warning,if(low>0) Red else Green,Modifier.weight(1f))
            }
        }
        item {
            SurfaceCard(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(17.dp),verticalAlignment=Alignment.CenterVertically) {
                    Icon(Icons.Default.AccountBalanceWallet,null,tint=if(cash.first)Green else Muted,modifier=Modifier.size(28.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) { Text(if(cash.first)"Caja abierta" else "Caja cerrada",fontWeight=FontWeight.Bold,color=Ink); Text(if(cash.first)"Efectivo esperado: ${money(cash.second)}" else "Abre caja para comenzar el turno",fontSize=12.sp,color=Muted) }
                    TextButton(onClick=onProducts) { Text("Inventario") }
                }
            }
        }
        item { Text("Accesos rápidos",fontWeight=FontWeight.ExtraBold,fontSize=17.sp,color=Navy) }
        item {
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                QuickAction("Vender",Icons.Default.PointOfSale,Orange,onSell,Modifier.weight(1f))
                QuickAction("Productos",Icons.Default.Inventory,Blue,onProducts,Modifier.weight(1f))
            }
        }
    }
}
@Composable
private fun MetricCard(label:String,value:String,icon:androidx.compose.ui.graphics.vector.ImageVector,tint:Color,modifier:Modifier=Modifier) {
    SurfaceCard(modifier) {
        Column(Modifier.padding(16.dp)) { Icon(icon,null,tint=tint,modifier=Modifier.size(24.dp)); Spacer(Modifier.height(10.dp)); Text(value,fontSize=25.sp,fontWeight=FontWeight.Black,color=Navy); Text(label,fontSize=12.sp,color=Muted) }
    }
}
@Composable
private fun QuickAction(label:String,icon:androidx.compose.ui.graphics.vector.ImageVector,tint:Color,onClick:()->Unit,modifier:Modifier=Modifier) {
    // Emil: feedback de presión instantáneo, scale(0.97) en ~160 ms ease-out.
    val interaction=remember{MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if(pressed)0.97f else 1f,animationSpec=tween(durationMillis=160,easing=CubicBezierEasing(0.23f,1f,0.32f,1f)),label="quick-press")
    SurfaceCard(modifier.graphicsLayer{scaleX=scale;scaleY=scale}.clickable(interactionSource=interaction,indication=null,onClick=onClick)) {
        Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically) { Icon(icon,null,tint=tint); Spacer(Modifier.width(9.dp)); Text(label,fontWeight=FontWeight.Bold,color=Ink) }
    }
}

@Composable
private fun ProductsScreen(db:Punto8Database,refresh:Int,onChanged:()->Unit,onMessage:(String)->Unit) {
    var search by remember { mutableStateOf("") }; var showAdd by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Product?>(null) }; var deleting by remember { mutableStateOf<Product?>(null) }
    val editingProd = editing
    if (editingProd != null) {
        ProductDetailScreen(db, editingProd, refresh, onDismiss = { editing = null }, onChanged = onChanged, onMessage = onMessage, onDeleteRequest = { deleting = editingProd; editing = null })
        return
    }
    val products=db.products(search)
    Column(Modifier.fillMaxSize().padding(horizontal=18.dp)) {
        Spacer(Modifier.height(20.dp)); Row(verticalAlignment=Alignment.CenterVertically) { Column(Modifier.weight(1f)){ScreenHeader("Productos","Catálogo e inventario")} ; FilledTonalIconButton(onClick={showAdd=true}){Icon(Icons.Default.Add,null)} }
        OutlinedTextField(search,{search=it},modifier=Modifier.fillMaxWidth(),placeholder={Text("Buscar por nombre, SKU o código")},leadingIcon={Icon(Icons.Default.Search,null)},singleLine=true,shape=RoundedCornerShape(16.dp))
        Spacer(Modifier.height(10.dp))
        LazyColumn(verticalArrangement=Arrangement.spacedBy(9.dp),contentPadding=PaddingValues(bottom=24.dp)) {
            items(products,key={it.id}) { p ->
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                        Surface(color=Color(0xFFEAF1FF),shape=RoundedCornerShape(13.dp)){Icon(Icons.Default.Inventory2,null,Modifier.padding(12.dp),tint=Blue)}
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) { Text(p.name,fontWeight=FontWeight.Bold,color=Ink); Text("${p.sku} · ${p.category}" + (if(p.brand.isNotBlank()) " · ${p.brand}" else "") + (if(p.weight.isNotBlank()) " · ${p.weight}" else ""),fontSize=11.sp,color=Muted); Text("Existencia: ${p.stock.toInt()} ${p.unit}  ·  Mínimo: ${p.minimum.toInt()}",fontSize=12.sp,color=if(p.stock<=p.minimum)Red else Muted) }
                        Column(horizontalAlignment=Alignment.End) { Text(money(p.price),fontWeight=FontWeight.ExtraBold,color=Navy); TextButton(onClick={editing=p}){Text("+ Stock")}; TextButton(onClick={deleting=p}){Text("Editar / borrar",fontSize=10.sp)} }
                    }
                }
            }
            if(products.isEmpty()) item { EmptyState("No hay productos","Agrega un producto o cambia la búsqueda.") }
        }
    }
    if(showAdd) AddProductDialog(onDismiss={showAdd=false},onSave={sku,n,c,price,cost,stock,min,barcode,brand,weight,unit->
        try{db.addProduct(sku,n,c,price,cost,stock,min,barcode,brand,weight,unit);showAdd=false;onChanged();onMessage("Producto guardado correctamente")}catch(e:Exception){onMessage(e.message?:"No se pudo guardar")}
    })

    deleting?.let { prod ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Borrar producto", fontWeight = FontWeight.Bold) },
            text = { Text("Se borrará ${34}${prod.name}${34} del almacén. Esta acción no se puede deshacer.") },
            confirmButton = { Button(onClick = { try { db.deleteProduct(prod.id); deleting = null; onChanged(); onMessage("Producto borrado.") } catch (e: Exception) { onMessage(e.message ?: "No se pudo borrar") } }, colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text("Borrar") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancelar") } })
    }
}

@Composable
private fun ProductDetailScreen(db:Punto8Database, prod:Product, refresh:Int, onDismiss:()->Unit, onChanged:()->Unit, onMessage:(String)->Unit, onDeleteRequest:()->Unit) {
    var sku by remember(prod.id){mutableStateOf(prod.sku)}
    var name by remember(prod.id){mutableStateOf(prod.name)}
    var category by remember(prod.id){mutableStateOf(prod.category)}
    var brand by remember(prod.id){mutableStateOf(prod.brand)}
    var weight by remember(prod.id){mutableStateOf(prod.weight)}
    var unit by remember(prod.id){mutableStateOf(prod.unit)}
    var price by remember(prod.id){mutableStateOf(prod.price.toString())}
    var cost by remember(prod.id){mutableStateOf(prod.cost.toString())}
    var stock by remember(prod.id){mutableStateOf(prod.stock.toString())}
    var addQty by remember(prod.id){mutableStateOf("")}
    var min by remember(prod.id){mutableStateOf(prod.minimum.toString())}
    var barcode by remember(prod.id){mutableStateOf(prod.barcode)}
    var err by remember(prod.id){mutableStateOf<String?>(null)}
    val shownStock = (stock.toDoubleOrNull() ?: prod.stock) + (addQty.toDoubleOrNull() ?: 0.0)
    BackHandler { onDismiss() }
    Column(Modifier.fillMaxSize().background(Canvas).padding(horizontal=18.dp)) {
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment=Alignment.CenterVertically) {
            FilledTonalIconButton(onClick=onDismiss){Icon(Icons.Default.ArrowBack,null)}
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)){ ScreenHeader(prod.name, "Editar producto o agregar stock") }
        }
        LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp), contentPadding=PaddingValues(bottom=24.dp)) {
            item { Text("Datos del producto",fontWeight=FontWeight.ExtraBold,color=Navy,fontSize=16.sp) }
            item {
                OutlinedTextField(sku,{sku=it;err=null},modifier=Modifier.fillMaxWidth(),label={Text("SKU (clave)")},singleLine=true,isError=err!=null)
            }
            item {
                OutlinedTextField(name,{name=it;err=null},modifier=Modifier.fillMaxWidth(),label={Text("Nombre")},singleLine=true,isError=err!=null)
            }
            item {
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(brand,{brand=it},modifier=Modifier.weight(1f),label={Text("Marca")},singleLine=true,placeholder={Text("Ej. Coca-Cola")})
                    OutlinedTextField(weight,{weight=it},modifier=Modifier.weight(1f),label={Text("Peso / presentación")},singleLine=true,placeholder={Text("Ej. 600 ml")})
                }
            }
            item {
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(category,{category=it},modifier=Modifier.weight(1f),label={Text("Categoría")},singleLine=true)
                    OutlinedTextField(unit,{unit=it},modifier=Modifier.weight(1f),label={Text("Unidad")},singleLine=true,placeholder={Text("Pieza, kg, litro")})
                }
            }
            item {
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(price,{price=it;err=null},modifier=Modifier.weight(1f),label={Text("Precio de venta")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true,isError=err!=null)
                    OutlinedTextField(cost,{cost=it;err=null},modifier=Modifier.weight(1f),label={Text("Costo")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true,isError=err!=null)
                }
            }
            item {
                OutlinedTextField(barcode,{barcode=it},modifier=Modifier.fillMaxWidth(),label={Text("Código de barras")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),singleLine=true)
            }
            item {
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text("Cantidad en almacén",fontWeight=FontWeight.Bold,color=Navy,fontSize=14.sp)
                        Text("Actual: ${prod.stock.toInt()} ${prod.unit}",color=Muted,fontSize=12.sp)
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                            OutlinedTextField(stock,{stock=it;err=null},modifier=Modifier.weight(1f),label={Text("Existencia actual")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true,isError=err!=null)
                            OutlinedTextField(min,{min=it;err=null},modifier=Modifier.weight(1f),label={Text("Mínimo")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true,isError=err!=null)
                        }
                        Text("Agregar más cantidad",fontWeight=FontWeight.Bold,color=Navy,fontSize=14.sp)
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                            OutlinedTextField(addQty,{addQty=it},modifier=Modifier.weight(1f),label={Text("Cantidad a agregar")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true,placeholder={Text("Ej. 24")})
                            OutlinedButton(onClick={
                                val q = addQty.toDoubleOrNull() ?: 0.0
                                if (q <= 0) { err = "Escribe una cantidad mayor que cero para agregar." }
                                else {
                                    try { db.addStock(prod.id,q); onChanged(); onMessage("Se agregaron ${q.toInt()} ${prod.unit} a ${prod.name}"); onDismiss() }
                                    catch (e:Exception) { err = e.message ?: "No se pudo agregar stock." }
                                }
                            }, modifier=Modifier.height(52.dp)) { Icon(Icons.Default.Add,null); Spacer(Modifier.width(4.dp)); Text("Agregar") }
                        }
                        Text("Existencia resultante: ${shownStock.toInt()} ${unit.ifBlank{"Pieza"}}",color=Muted,fontSize=12.sp)
                    }
                }
            }
            if (err != null) item { Text(err!!,color=Red,fontSize=12.sp) }
            item {
                Button(onClick={
                    try {
                        val newStock = (stock.toDoubleOrNull() ?: run { err="La existencia debe ser un número."; return@Button })
                        db.updateProduct(prod.id,sku,name,category,brand,weight,unit.ifBlank{"Pieza"},price.toDoubleOrNull() ?: run { err="El precio debe ser un número."; return@Button },cost.toDoubleOrNull() ?: 0.0,newStock,min.toDoubleOrNull() ?: 0.0,barcode)
                        onChanged(); onMessage("Producto actualizado."); onDismiss()
                    } catch (e:Exception) { err = e.message ?: "No se pudo guardar el producto." }
                }, colors=ButtonDefaults.buttonColors(containerColor=Orange), modifier=Modifier.fillMaxWidth().height(52.dp)) { Icon(Icons.Default.Edit,null); Spacer(Modifier.width(8.dp)); Text("Guardar cambios",fontWeight=FontWeight.Bold) }
            }
            item {
                OutlinedButton(onClick=onDeleteRequest, modifier=Modifier.fillMaxWidth(), colors=ButtonDefaults.outlinedButtonColors(contentColor=Red)) { Icon(Icons.Default.Delete,null); Spacer(Modifier.width(8.dp)); Text("Borrar producto del almacén") }
                Text("Al borrarlo ya no aparecerá en ventas ni en el almacén. El historial de ventas ya hechas no se borra.",fontSize=11.sp,color=Muted)
            }
        }
    }
}

@Composable
private fun AddProductDialog(onDismiss:()->Unit,onSave:(String,String,String,Double,Double,Double,Double,String,String,String,String)->Unit) {
    var sku by remember{mutableStateOf("")}; var name by remember{mutableStateOf("")}; var category by remember{mutableStateOf("General")}
    var brand by remember{mutableStateOf("")}; var weight by remember{mutableStateOf("")}; var unit by remember{mutableStateOf("Pieza")}; var barcode by remember{mutableStateOf("")}
    var price by remember{mutableStateOf("")}; var cost by remember{mutableStateOf("0")}; var stock by remember{mutableStateOf("0")}; var min by remember{mutableStateOf("0")}
    AlertDialog(onDismissRequest=onDismiss,title={Text("Nuevo producto",fontWeight=FontWeight.Bold)},text={
        Column(verticalArrangement=Arrangement.spacedBy(7.dp)) {
            OutlinedTextField(sku,{sku=it},label={Text("SKU")},singleLine=true)
            OutlinedTextField(name,{name=it},label={Text("Nombre")},singleLine=true)
            Row(horizontalArrangement=Arrangement.spacedBy(7.dp)){OutlinedTextField(brand,{brand=it},modifier=Modifier.weight(1f),label={Text("Marca")},singleLine=true);OutlinedTextField(weight,{weight=it},modifier=Modifier.weight(1f),label={Text("Peso")},singleLine=true,placeholder={Text("Ej. 600 ml")})}
            Row(horizontalArrangement=Arrangement.spacedBy(7.dp)){OutlinedTextField(category,{category=it},modifier=Modifier.weight(1f),label={Text("Categoría")},singleLine=true);OutlinedTextField(unit,{unit=it},modifier=Modifier.weight(1f),label={Text("Unidad")},singleLine=true)}
            OutlinedTextField(barcode,{barcode=it},label={Text("Código de barras")},singleLine=true)
            Row(horizontalArrangement=Arrangement.spacedBy(7.dp)){OutlinedTextField(price,{price=it},modifier=Modifier.weight(1f),label={Text("Precio")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(cost,{cost=it},modifier=Modifier.weight(1f),label={Text("Costo")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))}
            Row(horizontalArrangement=Arrangement.spacedBy(7.dp)){OutlinedTextField(stock,{stock=it},modifier=Modifier.weight(1f),label={Text("Existencia")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(min,{min=it},modifier=Modifier.weight(1f),label={Text("Mínimo")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))}
        }
    },confirmButton={Button(onClick={onSave(sku,name,category,price.toDoubleOrNull()?:0.0,cost.toDoubleOrNull()?:0.0,stock.toDoubleOrNull()?:0.0,min.toDoubleOrNull()?:0.0,barcode,brand,weight,unit)}){Text("Guardar")}},dismissButton={TextButton(onClick=onDismiss){Text("Cancelar")}})
}

@Composable
private fun SalesScreen(db:Punto8Database,refresh:Int,onChanged:()->Unit,onMessage:(String)->Unit) {
    val context=LocalContext.current
    var search by remember{mutableStateOf("")}; var cart by remember{mutableStateOf(listOf<CartLine>())}; var payment by remember{mutableStateOf("Efectivo")}; var showCharge by remember{mutableStateOf(false)}; var chargeAmount by remember{mutableStateOf("")}; var paymentRef by remember{mutableStateOf("")}
    val products=db.products(search); val total=cart.sumOf{it.total}
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
        Spacer(Modifier.height(18.dp)); ScreenHeader("Punto de venta","Selecciona productos y cobra")
        OutlinedTextField(search,{search=it},modifier=Modifier.fillMaxWidth(),placeholder={Text("Buscar producto o escanear código")},leadingIcon={Icon(Icons.Default.Search,null)},singleLine=true,shape=RoundedCornerShape(15.dp))
        Spacer(Modifier.height(9.dp))
        Text("Catálogo",fontWeight=FontWeight.Bold,color=Navy)
        LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(7.dp),contentPadding=PaddingValues(vertical=8.dp)) {
            items(products,key={it.id}) { p ->
                SurfaceCard(Modifier.fillMaxWidth().clickable {
                    val existing=cart.find{it.product.id==p.id}
                    cart=if(existing==null)cart+CartLine(p) else cart.map{if(it.product.id==p.id)it.copy(quantity=it.quantity+1)else it}
                }) {
                    Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)){Text(p.name,fontWeight=FontWeight.Bold,color=Ink);Text("${p.sku} · Disp. ${p.stock.toInt()}",fontSize=11.sp,color=Muted)}
                        Text(money(p.price),fontWeight=FontWeight.ExtraBold,color=Blue)
                        Spacer(Modifier.width(8.dp)); Icon(Icons.Default.AddCircle,null,tint=Orange)
                    }
                }
            }
        }
        SurfaceCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically){Text("Venta actual · ${cart.sumOf{it.quantity}} pzas.",fontWeight=FontWeight.Bold,color=Navy,modifier=Modifier.weight(1f));TextButton(onClick={cart=emptyList()}){Text("Vaciar")}}
                cart.takeLast(3).forEach { line -> Row(verticalAlignment=Alignment.CenterVertically){Text("${line.quantity} × ${line.product.name}",Modifier.weight(1f),fontSize=12.sp);Text(money(line.total),fontWeight=FontWeight.Bold);IconButton(onClick={cart=cart.filterNot{it.product.id==line.product.id}}){Icon(Icons.Default.Close,null,tint=Red)}} }
                Row(verticalAlignment=Alignment.CenterVertically){Text("TOTAL",fontWeight=FontWeight.Black,color=Navy);Spacer(Modifier.weight(1f));Text(money(total),fontSize=24.sp,fontWeight=FontWeight.Black,color=Orange)}
                Row(horizontalArrangement=Arrangement.spacedBy(7.dp)){listOf("Efectivo","Tarjeta","Transferencia").forEach{FilterChip(selected=payment==it,onClick={payment=it},label={Text(it)})}}
                Button(onClick={chargeAmount="";paymentRef="";showCharge=true},modifier=Modifier.fillMaxWidth().height(50.dp),enabled=cart.isNotEmpty(),shape=RoundedCornerShape(15.dp),colors=ButtonDefaults.buttonColors(containerColor=Orange)){Icon(Icons.Default.PointOfSale,null);Spacer(Modifier.width(8.dp));Text("Cobrar · ${money(total)}",fontWeight=FontWeight.ExtraBold)}
            }
        }
        Spacer(Modifier.height(8.dp))
    }
    if(showCharge){
        val received=chargeAmount.toDoubleOrNull()?:0.0
        val changeDue=if(payment=="Efectivo")(received-total).coerceAtLeast(0.0) else 0.0
        AlertDialog(onDismissRequest={showCharge=false},title={Text("Cobrar venta",fontWeight=FontWeight.Black,color=Navy)},text={
            Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){Text("TOTAL",fontWeight=FontWeight.Bold,color=Muted);Spacer(Modifier.weight(1f));Text(money(total),fontSize=22.sp,fontWeight=FontWeight.Black,color=Orange)}
                OutlinedTextField(chargeAmount,{chargeAmount=it},modifier=Modifier.fillMaxWidth(),label={Text("¿Con cuánto te pagaron?")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true)
                if(payment=="Tarjeta"||payment=="Transferencia"){
                    Text("Pago con $payment por ${money(total)}.",fontSize=12.sp,color=Muted)
                    OutlinedTextField(paymentRef,{paymentRef=it},modifier=Modifier.fillMaxWidth(),label={Text(if(payment=="Transferencia")"Folio de transferencia (opcional)" else "Folio de tarjeta (opcional)")},placeholder={Text(if(payment=="Transferencia")"Ej. 0123456789" else "Ej. 001234")},singleLine=true)
                }
                else if(received>0.0) Row(verticalAlignment=Alignment.CenterVertically){Text("Cambio:",fontWeight=FontWeight.Bold,color=Navy);Spacer(Modifier.weight(1f));Text(money(changeDue),fontSize=20.sp,fontWeight=FontWeight.Black,color=if(received>=total)Green else Red)}
                Text("Al cobrar se imprime el ticket automáticamente.",fontSize=12.sp,color=Muted)
            }
        },confirmButton={Button(onClick={
            try{val amount=if(payment=="Efectivo")received else total;val result=db.checkout(cart,payment,amount,reference=if(payment=="Efectivo")"" else paymentRef);showCharge=false;cart=emptyList();chargeAmount="";paymentRef="";onChanged();onMessage("Venta ${result.first} completada. Cambio: ${money(result.second)}");db.saleDetailByTicket(result.first)?.let{detail->printInBackground(context,db,detail){msg->onMessage(msg)}}}
            catch(e:Exception){onMessage(e.message?:"No se pudo completar la venta")}
        },enabled=payment!="Efectivo"||received>=total,colors=ButtonDefaults.buttonColors(containerColor=Orange)){Icon(Icons.Default.PointOfSale,null);Spacer(Modifier.width(6.dp));Text("Cobrar",fontWeight=FontWeight.ExtraBold)}},dismissButton={TextButton(onClick={showCharge=false}){Text("Cancelar")}})
    }
}

@Composable
private fun CashScreen(db:Punto8Database,refresh:Int,onChanged:()->Unit,onMessage:(String)->Unit) {
    var amount by remember{mutableStateOf("")}; var showClose by remember{mutableStateOf(false)}
    val state=db.cashState()
    Column(Modifier.fillMaxSize().padding(18.dp)) {
        Spacer(Modifier.height(20.dp)); ScreenHeader("Control de caja","Apertura, efectivo esperado y corte")
        SurfaceCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp)) {
                Text(if(state.first)"CAJA ABIERTA" else "CAJA CERRADA",fontWeight=FontWeight.Bold,color=if(state.first)Green else Muted,letterSpacing=1.sp)
                Text(money(state.second),fontSize=34.sp,fontWeight=FontWeight.Black,color=Navy)
                Text("Efectivo esperado",fontSize=12.sp,color=Muted)
                Spacer(Modifier.height(18.dp))
                if(!state.first) {
                    OutlinedTextField(amount,{amount=it},modifier=Modifier.fillMaxWidth(),label={Text("Fondo inicial")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
                    Button(onClick={try{db.openCash(amount.toDoubleOrNull()?:0.0);amount="";onChanged();onMessage("Caja abierta")}catch(e:Exception){onMessage(e.message?:"Error")}},modifier=Modifier.fillMaxWidth()){Text("Abrir caja")}
                } else {
                    Button(onClick={showClose=true},modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=Orange)){Text("Realizar corte de caja")}
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("Las ventas en efectivo se agregan al efectivo esperado cuando existe una sesión abierta.",fontSize=13.sp,color=Muted)
    }
    if(showClose) {
        var counted by remember{mutableStateOf("")}
        AlertDialog(onDismissRequest={showClose=false},title={Text("Cerrar caja")},text={OutlinedTextField(counted,{counted=it},label={Text("Efectivo contado")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))},confirmButton={Button(onClick={try{val diff=db.closeCash(counted.toDoubleOrNull()?:0.0);showClose=false;onChanged();onMessage("Corte realizado. Diferencia: ${money(diff)}")}catch(e:Exception){onMessage(e.message?:"Error")}}){Text("Confirmar corte")}},dismissButton={TextButton(onClick={showClose=false}){Text("Cancelar")}})
    }
}

@Composable
private fun MoreScreen(db:Punto8Database,onNavigate:(String)->Unit,onChanged:()->Unit,onMessage:(String)->Unit) {
    var name by remember{mutableStateOf(db.setting("business_name","Mi negocio"))}
    Column(Modifier.fillMaxSize().padding(18.dp)) {
        Spacer(Modifier.height(20.dp)); ScreenHeader("Más herramientas","Historial y configuración")
        listOf("Historial de ventas","Inventario","Configuración").forEach { item ->
            SurfaceCard(Modifier.fillMaxWidth().padding(bottom=9.dp).clickable{if(item=="Inventario")onNavigate("Productos") else if(item=="Historial de ventas")onNavigate("Historial") else onNavigate("Configuración")}) {
                Row(Modifier.padding(17.dp),verticalAlignment=Alignment.CenterVertically){Icon(if(item=="Historial de ventas")Icons.Default.ReceiptLong else if(item=="Inventario")Icons.Default.Warehouse else Icons.Default.Settings,null,tint=Blue);Spacer(Modifier.width(12.dp));Text(item,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f));Icon(Icons.Default.ChevronRight,null,tint=Muted)}
            }
        }
        OutlinedTextField(name,{name=it},modifier=Modifier.fillMaxWidth(),label={Text("Nombre del negocio")})
        Button(onClick={db.saveSetting("business_name",name);onChanged();onMessage("Configuración guardada")},modifier=Modifier.fillMaxWidth()){Text("Guardar negocio")}
        Spacer(Modifier.height(18.dp)); Text("Punto8 Móvil V1.0.9",fontSize=12.sp,color=Muted)
    }
}

@Composable
private fun SalesHistoryScreen(db: Punto8Database, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val sales = db.sales()
    var selected by remember { mutableStateOf<SaleDetail?>(null) }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(20.dp)); ScreenHeader("Historial de ventas", "Ventas registradas en este dispositivo")
        if (sales.isEmpty()) { EmptyState("Sin ventas", "Las ventas completadas aparecerán aquí.") } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(sales, key = { it.id }) { sale ->
                    SurfaceCard(Modifier.fillMaxWidth().clickable { selected = db.saleDetailById(sale.id) }) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(color = Color(0xFFEAF1FF), shape = RoundedCornerShape(13.dp)) { Icon(Icons.Default.ReceiptLong, null, Modifier.padding(12.dp), tint = Blue) }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) { Text(sale.ticket, fontWeight = FontWeight.Bold, color = Ink); Text("${db.dateLabel(sale.date)} · ${sale.payment} · ${sale.status}", fontSize = 11.sp, color = Muted) }
                            Text(money(sale.total), fontWeight = FontWeight.ExtraBold, color = Navy)
                        }
                    }
                }
            }
        }
    }
    selected?.let { detail ->
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(detail.sale.ticket, fontWeight = FontWeight.Bold) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${db.dateLabel(detail.sale.date)} · ${detail.sale.payment}", fontSize = 12.sp, color = Muted)
                if (detail.sale.reference.isNotBlank()) Text("Folio: ${detail.sale.reference}", fontSize = 12.sp, color = Muted)
                detail.items.forEach { item -> Row { Text("${item.quantity.toInt()} × ${item.name}", Modifier.weight(1f), fontSize = 13.sp); Text(money(item.lineTotal), fontSize = 13.sp, fontWeight = FontWeight.Bold) } }
                HorizontalDivider(color = Color(0xFFE2E8F0))
                Row { Text("TOTAL", Modifier.weight(1f), fontWeight = FontWeight.Black, color = Navy); Text(money(detail.sale.total), fontWeight = FontWeight.Black, color = Orange) }
            }
        }, confirmButton = {
            Button(onClick = { printInBackground(context, db, detail) { msg -> onMessage(msg) } }, colors = ButtonDefaults.buttonColors(containerColor = Orange)) { Icon(Icons.Default.Print, null); Spacer(Modifier.width(6.dp)); Text("Reimprimir") }
        }, dismissButton = { TextButton(onClick = { selected = null }) { Text("Cerrar") } })
    }
}

@Composable
private fun SettingsScreen(db: Punto8Database, user: String, onChanged: () -> Unit, onMessage: (String) -> Unit, onLogout: () -> Unit) {
    val context = LocalContext.current
    var business by remember { mutableStateOf(db.setting("business_name", "Mi negocio")) }
    var currency by remember { mutableStateOf(db.setting("currency", "MXN")) }
    var showChangeUser by remember { mutableStateOf(false) }
    var showReset by remember { mutableStateOf(false) }
    var devices by remember { mutableStateOf<List<BluetoothDevice>>(emptyList()) }
    var printerAddress by remember { mutableStateOf(db.printerAddress()) }
    var printerName by remember { mutableStateOf("") }
    var printerWidthMm by remember { mutableStateOf(printerWidthMm(db)) }
    var showDemoConfirm by remember { mutableStateOf(false) }
    var logoBitmap by remember { mutableStateOf(loadLogoBitmap(context)) }
    var ticketAddress by remember { mutableStateOf(db.setting("business_address")) }
    var ticketPhone by remember { mutableStateOf(db.setting("business_phone")) }
    var ticketWhatsapp by remember { mutableStateOf(db.setting("business_whatsapp")) }
    var ticketMessage by remember { mutableStateOf(db.setting("ticket_message")) }
    var ticketFooter by remember { mutableStateOf(db.setting("ticket_footer")) }
    val logoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val bmp = BitmapFactory.decodeStream(input)
                    if (bmp != null) { logoBitmap = saveLogoBitmap(context, bmp); onMessage("Logo guardado. Se imprimirá en las notas.") }
                    else onMessage("No se pudo leer la imagen seleccionada.")
                }
            } catch (e: Exception) { onMessage(e.message ?: "No se pudo guardar el logo") }
        }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (BluetoothPrinter.hasConnectPermission(context)) {
            devices = BluetoothPrinter.allBonded(context)
            if (devices.isEmpty()) onMessage("No hay dispositivos Bluetooth vinculados. Víncula primero la impresora en los ajustes del teléfono.")
        } else onMessage("Se necesita el permiso de Bluetooth para buscar impresoras. Actívalo en Ajustes > Aplicaciones > Punto8.")
    }
    fun searchPrinters() {
        val needed = BluetoothPrinter.requiredPermissions().filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isEmpty()) {
            devices = BluetoothPrinter.allBonded(context)
            if (devices.isEmpty()) onMessage("No hay dispositivos Bluetooth vinculados. Víncula primero la impresora en los ajustes del teléfono.")
        } else permLauncher.launch(needed.toTypedArray())
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(20.dp)); ScreenHeader("Configuración", "Negocio, acceso e impresora Bluetooth")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 28.dp)) {

            item {
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Negocio", fontWeight = FontWeight.ExtraBold, color = Navy, fontSize = 16.sp)
                        OutlinedTextField(business, { business = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Nombre del negocio") }, singleLine = true)
                        Text("Logo para las notas", fontWeight = FontWeight.Bold, color = Navy, fontSize = 13.sp)
                        if (logoBitmap != null) {
                            Image(bitmap = logoBitmap!!.asImageBitmap(), contentDescription = "Logo del negocio", modifier = Modifier.fillMaxWidth().height(90.dp), contentScale = ContentScale.Fit)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { logoLauncher.launch("image/*") }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.PhotoLibrary, null); Spacer(Modifier.width(6.dp)); Text("Cambiar logo") }
                                OutlinedButton(onClick = { deleteLogo(context); logoBitmap = null; onMessage("Logo eliminado") }, modifier = Modifier.weight(1f), colors = ButtonDefaults.outlinedButtonColors(contentColor = Red)) { Icon(Icons.Default.Delete, null); Spacer(Modifier.width(6.dp)); Text("Quitar logo") }
                            }
                        } else {
                            OutlinedButton(onClick = { logoLauncher.launch("image/*") }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.AddPhotoAlternate, null); Spacer(Modifier.width(6.dp)); Text("Agregar logo del negocio") }
                            Text("El logo se imprimirá arriba del ticket. Sin logo, la nota sale solo con texto.", fontSize = 11.sp, color = Muted)
                        }
                        OutlinedTextField(currency, { currency = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Moneda") }, singleLine = true)
                        Button(onClick = { db.saveSetting("business_name", business); db.saveSetting("currency", currency); onChanged(); onMessage("Configuración guardada") }, colors = ButtonDefaults.buttonColors(containerColor = Blue)) { Text("Guardar negocio") }
                    }
                }
            }

            item {
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Configuración del ticket", fontWeight = FontWeight.ExtraBold, color = Navy, fontSize = 16.sp)
                        Text("Estos datos salen en todas las notas impresas. Todos son opcionales: si dejas un campo vacío, no se imprime.", fontSize = 12.sp, color = Muted)
                        OutlinedTextField(ticketAddress, { ticketAddress = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Dirección del negocio") }, placeholder = { Text("Ej. Calle Morelos 120, Centro") }, minLines = 1, maxLines = 2)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(ticketPhone, { ticketPhone = it }, modifier = Modifier.weight(1f), label = { Text("Teléfono") }, placeholder = { Text("Ej. 55 1234 5678") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                            OutlinedTextField(ticketWhatsapp, { ticketWhatsapp = it }, modifier = Modifier.weight(1f), label = { Text("WhatsApp") }, placeholder = { Text("Ej. 55 1234 5678") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                        }
                        OutlinedTextField(ticketMessage, { ticketMessage = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Mensaje del ticket (opcional)") }, placeholder = { Text("Ej. Horario: lun a sáb 9 a 20 h. Guardar este ticket como garantía.") }, minLines = 2, maxLines = 4)
                        OutlinedTextField(ticketFooter, { ticketFooter = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Mensaje al final (opcional)") }, placeholder = { Text("Ej. Síguenos en redes o revisa cambios en 7 días con este ticket.") }, minLines = 1, maxLines = 3)
                        Button(onClick = { db.saveSetting("business_address", ticketAddress.trim()); db.saveSetting("business_phone", ticketPhone.trim()); db.saveSetting("business_whatsapp", ticketWhatsapp.trim()); db.saveSetting("ticket_message", ticketMessage.trim()); db.saveSetting("ticket_footer", ticketFooter.trim()); onChanged(); onMessage("Datos del ticket guardados") }, colors = ButtonDefaults.buttonColors(containerColor = Blue)) { Text("Guardar datos del ticket") }
                    }
                }
            }

            item {
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Acceso al sistema", fontWeight = FontWeight.ExtraBold, color = Navy, fontSize = 16.sp)
                        Text("Usuario actual: $user", color = Muted, fontSize = 12.sp)
                        Button(onClick = { showChangeUser = true }, colors = ButtonDefaults.buttonColors(containerColor = Orange)) { Icon(Icons.Default.Person, null); Spacer(Modifier.width(8.dp)); Text("Cambiar o crear nuevo usuario") }
                        TextButton(onClick = onLogout) { Text("Cerrar sesión", color = Red) }
                        Text("Si instalas la app en otro equipo, el acceso vuelve a ser el inicial del dispositivo.", fontSize = 11.sp, color = Muted)
                    }
                }
            }

            item {
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Impresora Bluetooth", fontWeight = FontWeight.ExtraBold, color = Navy, fontSize = 16.sp)
                        Text("Ancho del papel de la impresora", fontWeight = FontWeight.Bold, color = Navy, fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = printerWidthMm == 58, onClick = { printerWidthMm = 58; db.saveSetting("printer_width_mm", "58"); onChanged(); onMessage("Impresora configurada en 58 mm") }, label = { Text("58 mm") }, modifier = Modifier.weight(1f))
                            FilterChip(selected = printerWidthMm == 80, onClick = { printerWidthMm = 80; db.saveSetting("printer_width_mm", "80"); onChanged(); onMessage("Impresora configurada en 80 mm") }, label = { Text("80 mm") }, modifier = Modifier.weight(1f))
                        }
                        Text(if (printerWidthMm == 80) "Ticket ancho (48 caracteres). El logo sale a 576 pts." else "Ticket angosto (32 caracteres). El logo sale a 384 pts.", fontSize = 11.sp, color = Muted)
                        val adapter = BluetoothPrinter.adapter()
                        if (adapter == null) {
                            Text("Este equipo no tiene Bluetooth.", color = Red, fontSize = 13.sp)
                        } else {
                            if (!adapter.isEnabled) Text("Bluetooth apagado. Enciéndelo y vuelve a intentar.", color = Red, fontSize = 13.sp)
                            Text(if (printerAddress.isBlank()) "Sin impresora configurada." else "Configurada: ${printerName.ifBlank { printerAddress }}", color = Muted, fontSize = 12.sp)
                            OutlinedButton(onClick = { searchPrinters() }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Bluetooth, null); Spacer(Modifier.width(8.dp)); Text("Buscar impresoras vinculadas") }
                            if (devices.isNotEmpty()) {
                                devices.forEach { device ->
                                    Row(Modifier.fillMaxWidth().clickable {
                                        val name = try { device.name ?: device.address } catch (e: SecurityException) { device.address }
                                        printerAddress = device.address; printerName = name
                                        db.savePrinterAddress(device.address); onChanged(); onMessage("Impresora configurada: $name")
                                    }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Print, null, tint = Blue); Spacer(Modifier.width(10.dp))
                                        Text(try { device.name ?: device.address } catch (e: SecurityException) { device.address }, Modifier.weight(1f), fontSize = 13.sp, color = Ink)
                                        if (device.address == printerAddress) Icon(Icons.Default.Check, null, tint = Green)
                                    }
                                }
                            }
                            Button(onClick = {
                                val detail = db.saleDetailByTicket("PRUEBA")
                                if (detail != null) printInBackground(context, db, detail) { msg -> onMessage(msg) }
                                else {
                                    // Ticket de prueba sin venta previa
                                    val fake = SaleDetail(Sale(0, "PRUEBA", "2026-01-01T10:00:00", 18.0, "Efectivo", "Prueba"), listOf(SaleItem("Producto de prueba", 1.0, 18.0, 18.0)))
                                    printInBackground(context, db, fake) { msg -> onMessage(msg) }
                                }
                            }, colors = ButtonDefaults.buttonColors(containerColor = Orange), modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Print, null); Spacer(Modifier.width(8.dp)); Text("Imprimir ticket de prueba") }
                        }
                    }
                }
            }

            item {
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Datos de demostración", fontWeight = FontWeight.ExtraBold, color = Navy, fontSize = 16.sp)
                        Text("Agrega productos de ejemplo para probar ventas, stock y caja. Solo funciona si el catálogo está vacío.", fontSize = 12.sp, color = Muted)
                        OutlinedButton(onClick = { showDemoConfirm = true }, modifier = Modifier.fillMaxWidth()) { Text("Agregar productos demo") }
                    }
                }
            }

            item {
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Zona de peligro", fontWeight = FontWeight.ExtraBold, color = Red, fontSize = 16.sp)
                        Text("Borra totalmente lo configurado: productos, ventas, caja, ajustes del negocio, logo e impresora. El usuario y la contraseña vuelven a los iniciales. Esta acción no se puede deshacer.", fontSize = 12.sp, color = Muted)
                        OutlinedButton(onClick = { showReset = true }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = Red), border = androidx.compose.foundation.BorderStroke(1.dp, Red)) { Icon(Icons.Default.Delete, null); Spacer(Modifier.width(8.dp)); Text("Borrar todo lo configurado") }
                    }
                }
            }

            item { Text("Punto8 Móvil V1.0.9 · ${db.productCount()} productos · ${db.sales().size} ventas", fontSize = 11.sp, color = Muted) }
        }
    }

    if (showChangeUser) {
        var masterKey by remember { mutableStateOf("") }
        var authorized by remember { mutableStateOf(false) }
        var nu by remember { mutableStateOf("") }
        var np by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        var done by remember { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { showChangeUser = false }, title = { Text(if (done) "Acceso actualizado" else "Cambiar o crear nuevo usuario", fontWeight = FontWeight.Bold) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (done) {
                    Text("Usuario y contraseña actualizados. Úsalos en el próximo inicio de sesión.", fontSize = 13.sp, color = Ink)
                } else if (!authorized) {
                    Text("Ingresa la clave maestra para continuar.", fontSize = 13.sp, color = Muted)
                    OutlinedTextField(masterKey, { masterKey = it; err = null }, modifier = Modifier.fillMaxWidth(), label = { Text("Clave maestra") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), isError = err != null)
                    if (err != null) Text(err!!, color = Red, fontSize = 12.sp)
                } else {
                    Text("Clave correcta. Escribe el nuevo acceso.", fontSize = 13.sp, color = Green)
                    OutlinedTextField(nu, { nu = it; err = null }, modifier = Modifier.fillMaxWidth(), label = { Text("Nuevo usuario") }, singleLine = true, isError = err != null)
                    OutlinedTextField(np, { np = it; err = null }, modifier = Modifier.fillMaxWidth(), label = { Text("Nueva contraseña (mín. 4)") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), isError = err != null)
                    if (err != null) Text(err!!, color = Red, fontSize = 12.sp)
                }
            }
        }, confirmButton = {
            if (done) {
                Button(onClick = { showChangeUser = false }, colors = ButtonDefaults.buttonColors(containerColor = Orange)) { Text("Cerrar") }
            } else if (!authorized) {
                Button(onClick = { if (masterKey == "1208") { authorized = true; err = null } else err = "Clave maestra incorrecta." }, colors = ButtonDefaults.buttonColors(containerColor = Orange)) { Text("Verificar") }
            } else {
                Button(onClick = {
                    try { db.changeCredentials(nu, np); done = true; onChanged(); onMessage("Usuario y contraseña actualizados.") }
                    catch (e: Exception) { err = e.message ?: "No se pudo actualizar el acceso." }
                }, colors = ButtonDefaults.buttonColors(containerColor = Orange)) { Text("Guardar") }
            }
        }, dismissButton = { if (!done) TextButton(onClick = { showChangeUser = false }) { Text("Cancelar") } })
    }

    if (showReset) {
        var masterReset by remember { mutableStateOf("") }
        var confirmReset by remember { mutableStateOf(false) }
        var errReset by remember { mutableStateOf<String?>(null) }
        AlertDialog(onDismissRequest = { showReset = false }, title = { Text("Borrar totalmente lo configurado", fontWeight = FontWeight.Bold, color = Red) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!confirmReset) {
                    Text("Para continuar, ingresa la clave maestra.", fontSize = 13.sp, color = Muted)
                    OutlinedTextField(masterReset, { masterReset = it; errReset = null }, modifier = Modifier.fillMaxWidth(), label = { Text("Clave maestra") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), isError = errReset != null)
                    if (errReset != null) Text(errReset!!, color = Red, fontSize = 12.sp)
                } else {
                    Text("¿Seguro que quieres borrar todo? Se eliminarán productos, ventas, caja, ajustes, logo e impresora. El usuario y la contraseña vuelven a los iniciales y tendrás que iniciar sesión de nuevo.", fontSize = 13.sp, color = Ink)
                }
            }
        }, confirmButton = {
            if (!confirmReset) {
                Button(onClick = { if (masterReset == "1208") { confirmReset = true; errReset = null } else errReset = "Clave maestra incorrecta." }, colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text("Verificar") }
            } else {
                Button(onClick = {
                    try {
                        db.resetAllData()
                        deleteLogo(context)
                        showReset = false
                        onMessage("Todo lo configurado fue borrado.")
                        SessionPrefs(context).clear()
                        onLogout()
                    } catch (e: Exception) { errReset = e.message ?: "No se pudo borrar." }
                }, colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text("Borrar todo") }
            }
        }, dismissButton = { TextButton(onClick = { showReset = false }) { Text("Cancelar") } })
    }

    if (showDemoConfirm) {
        AlertDialog(onDismissRequest = { showDemoConfirm = false }, title = { Text("Productos demo") },
            text = { Text("Se agregarán 8 productos de ejemplo al catálogo.") },
            confirmButton = { Button(onClick = {
                val n = db.seedDemoProducts(); showDemoConfirm = false; onChanged()
                onMessage(if (n > 0) "Se agregaron $n productos demo." else "El catálogo ya tiene productos.")
            }) { Text("Agregar") } },
            dismissButton = { TextButton(onClick = { showDemoConfirm = false }) { Text("Cancelar") } })
    }
}

@Composable
private fun EmptyState(title:String,description:String) {
    Column(Modifier.fillMaxWidth().padding(30.dp),horizontalAlignment=Alignment.CenterHorizontally) { Icon(Icons.Default.Inbox,null,tint=Muted,modifier=Modifier.size(38.dp));Spacer(Modifier.height(8.dp));Text(title,fontWeight=FontWeight.Bold,color=Ink);Text(description,color=Muted,fontSize=12.sp) }
}
