package com.example.logistics.data

import android.content.Context
import androidx.room.*
import com.example.logistics.domain.Passwords
import kotlinx.coroutines.flow.Flow

object Role { const val DISPATCHER = "DISPATCHER"; const val COURIER = "COURIER"; const val STAFF = "STAFF"; const val MANAGER = "MANAGER"
    /** Диспетчер и менеджер управляют перевозками, ПВЗ и автопарком. */
    fun manages(role: String?) = role == DISPATCHER || role == MANAGER
}
object Status { const val NEW = "NEW"; const val ASSIGNED = "ASSIGNED"; const val PICKED = "PICKED"; const val DELIVERED = "DELIVERED"; const val DONE = "DONE"; const val CANCELLED = "CANCELLED"
    fun active(trip: String) = trip != DONE && trip != CANCELLED
}

@Entity(tableName = "users", indices = [Index(value = ["login"], unique = true)])
data class User(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val login: String, val passwordHash: String, val role: String, val name: String,
    val courierId: Long? = null, val pvzId: Long? = null
)

@Entity(tableName = "pvz")
data class Pvz(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val address: String, val lat: Double, val lon: Double)

@Entity(tableName = "couriers")
data class Courier(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String, val phone: String, val license: String, val photoPath: String? = null
)

@Entity(tableName = "vehicles", indices = [Index(value = ["plate"], unique = true)])
data class Vehicle(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val plate: String, val model: String, val maxLoadKg: Double, val fuelPer100: Double, val courierId: Long? = null
)

@Entity(tableName = "products")
data class Product(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val weightKg: Double)

@Entity(tableName = "stock", primaryKeys = ["pvzId", "productId"])
data class Stock(val pvzId: Long, val productId: Long, val qty: Int, val minQty: Int)

@Entity(tableName = "trips")
data class Trip(@PrimaryKey(autoGenerate = true) val id: Long = 0, val courierId: Long, val vehicleId: Long, val status: String, val createdAt: Long)

@Entity(tableName = "shipments")
data class Shipment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fromPvzId: Long, val toPvzId: Long, val productId: Long, val qty: Int,
    val status: String = Status.NEW, val tripId: Long? = null
)

@Entity(tableName = "messages", indices = [Index(value = ["uid"], unique = true)])
data class Message(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String, val chat: String, val sender: String, val text: String,
    val photoPath: String? = null, val audioPath: String? = null,
    val time: Long, val sent: Boolean = false
)

data class StockRow(val pvzId: Long, val productId: Long, val qty: Int, val minQty: Int, val name: String, val weightKg: Double, val pvzName: String)

data class ShipmentRow(
    val id: Long, val fromPvzId: Long, val toPvzId: Long, val productId: Long, val qty: Int,
    val status: String, val tripId: Long?, val product: String, val weightKg: Double, val fromName: String, val toName: String
)

private const val STOCK_SQL = "SELECT s.pvzId, s.productId, s.qty, s.minQty, p.name, p.weightKg, z.name AS pvzName " +
    "FROM stock s JOIN products p ON p.id = s.productId JOIN pvz z ON z.id = s.pvzId"

private const val SHIPMENT_SQL = "SELECT h.id, h.fromPvzId, h.toPvzId, h.productId, h.qty, h.status, h.tripId, " +
    "p.name AS product, p.weightKg, a.name AS fromName, b.name AS toName FROM shipments h " +
    "JOIN products p ON p.id = h.productId JOIN pvz a ON a.id = h.fromPvzId JOIN pvz b ON b.id = h.toPvzId"

@Dao
interface AppDao {
    @Insert suspend fun addUser(u: User): Long
    @Query("SELECT * FROM users WHERE login = :login") suspend fun userByLogin(login: String): User?
    @Query("SELECT * FROM users ORDER BY name") suspend fun users(): List<User>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun savePvz(p: Pvz): Long
    @Query("SELECT * FROM pvz ORDER BY name") suspend fun pvzList(): List<Pvz>
    @Query("SELECT * FROM pvz WHERE id = :id") suspend fun pvz(id: Long): Pvz?

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveCourier(c: Courier): Long
    @Query("SELECT * FROM couriers ORDER BY name") suspend fun couriers(): List<Courier>
    @Query("SELECT * FROM couriers WHERE id = :id") suspend fun courier(id: Long): Courier?

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveVehicle(v: Vehicle): Long
    @Query("SELECT * FROM vehicles ORDER BY plate") suspend fun vehicles(): List<Vehicle>
    @Query("SELECT * FROM vehicles WHERE id = :id") suspend fun vehicle(id: Long): Vehicle?

    @Insert suspend fun addProduct(p: Product): Long
    @Query("SELECT * FROM products ORDER BY name") suspend fun products(): List<Product>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveStock(s: Stock)
    @Query("SELECT * FROM stock WHERE pvzId = :pvzId AND productId = :productId") suspend fun stock(pvzId: Long, productId: Long): Stock?
    @Query("$STOCK_SQL WHERE s.pvzId = :pvzId ORDER BY p.name") fun stockAt(pvzId: Long): Flow<List<StockRow>>
    @Query("$STOCK_SQL WHERE s.qty < s.minQty ORDER BY z.name") suspend fun lowStock(): List<StockRow>
    @Query("SELECT COALESCE(SUM(qty), 0) FROM shipments WHERE fromPvzId = :pvzId AND productId = :productId AND status IN ('NEW','ASSIGNED')")
    suspend fun reserved(pvzId: Long, productId: Long): Int

    @Insert suspend fun addShipment(s: Shipment): Long
    @Update suspend fun updateShipment(s: Shipment)
    @Query("SELECT * FROM shipments WHERE id = :id") suspend fun shipment(id: Long): Shipment?
    @Query("$SHIPMENT_SQL ORDER BY h.id DESC") suspend fun shipments(): List<ShipmentRow>
    @Query("$SHIPMENT_SQL WHERE h.tripId = :tripId ORDER BY h.id") suspend fun tripShipments(tripId: Long): List<ShipmentRow>

    @Insert suspend fun addTrip(t: Trip): Long
    @Update suspend fun updateTrip(t: Trip)
    @Query("SELECT * FROM trips WHERE id = :id") suspend fun trip(id: Long): Trip?
    @Query("SELECT * FROM trips ORDER BY id DESC") suspend fun trips(): List<Trip>

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addMessage(m: Message): Long
    @Query("SELECT * FROM messages WHERE chat = :chat ORDER BY time") fun messages(chat: String): Flow<List<Message>>
    @Query("SELECT * FROM messages WHERE chat = :chat AND sent = 0 AND photoPath IS NULL AND audioPath IS NULL") suspend fun unsent(chat: String): List<Message>
    @Query("UPDATE messages SET sent = 1 WHERE uid = :uid") suspend fun markSent(uid: String)
}

@Database(
    entities = [User::class, Pvz::class, Courier::class, Vehicle::class, Product::class, Stock::class, Trip::class, Shipment::class, Message::class],
    version = 1, exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        @Volatile private var instance: AppDatabase? = null
        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "logistics.db")
                .build().also { instance = it }
        }
    }
}

/** Демонстрационные данные при первом запуске. Координаты ПВЗ можно заменить на свой город. */
suspend fun seed(dao: AppDao) {
    if (dao.userByLogin("manager") == null) {
        dao.addUser(User(login = "manager", passwordHash = Passwords.hash("1234"), role = Role.MANAGER, name = "Менеджер"))
    }
    if (dao.userByLogin("dispatcher") != null) return
    val points = listOf(
        Pvz(name = "ПВЗ Центр", address = "Тверская ул., 10", lat = 55.7633, lon = 37.6088),
        Pvz(name = "ПВЗ Север", address = "Дмитровское ш., 30", lat = 55.8426, lon = 37.5756),
        Pvz(name = "ПВЗ Юг", address = "Варшавское ш., 87", lat = 55.6428, lon = 37.6210),
        Pvz(name = "ПВЗ Восток", address = "Щёлковское ш., 26", lat = 55.8104, lon = 37.7834),
        Pvz(name = "ПВЗ Запад", address = "Кутузовский пр-т, 36", lat = 55.7415, lon = 37.5336)
    ).map { dao.savePvz(it) }
    val products = listOf(
        Product(name = "Коробка S", weightKg = 2.0),
        Product(name = "Коробка M", weightKg = 8.0),
        Product(name = "Коробка L", weightKg = 20.0),
        Product(name = "Бытовая техника", weightKg = 45.0)
    ).map { dao.addProduct(it) }
    points.forEachIndexed { i, z -> products.forEachIndexed { j, p -> dao.saveStock(Stock(z, p, 40 - i * 6 - j * 5 + 8, 10)) } }
    val c1 = dao.saveCourier(Courier(name = "Иван Петров", phone = "+7 900 000-00-01", license = "77 01 123456"))
    val c2 = dao.saveCourier(Courier(name = "Анна Смирнова", phone = "+7 900 000-00-02", license = "77 02 654321"))
    dao.saveVehicle(Vehicle(plate = "А123ВС77", model = "ГАЗель Next", maxLoadKg = 1500.0, fuelPer100 = 13.0, courierId = c1))
    dao.saveVehicle(Vehicle(plate = "К456МН77", model = "Lada Largus", maxLoadKg = 600.0, fuelPer100 = 9.0, courierId = c2))
    val pass = Passwords.hash("1234")
    dao.addUser(User(login = "dispatcher", passwordHash = pass, role = Role.DISPATCHER, name = "Диспетчер"))
    dao.addUser(User(login = "courier", passwordHash = pass, role = Role.COURIER, name = "Иван Петров", courierId = c1))
    dao.addUser(User(login = "anna", passwordHash = pass, role = Role.COURIER, name = "Анна Смирнова", courierId = c2))
    dao.addUser(User(login = "pvz", passwordHash = pass, role = Role.STAFF, name = "Сотрудник ПВЗ Центр", pvzId = points[0]))
}
