package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "transfer_records")
data class TransferRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val direction: String,
    val method: String,
    val peerName: String,
    val status: String,
    val sha256Prefix: String,
    val localPathOrUri: String,
    val speedBytesPerSec: Double,
    val timestampMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "vault_roots")
data class VaultRootEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val treeUri: String,
    val displayName: String,
    val isFolder: Boolean,
    val itemCountHint: Int = 0,
    val addedAtMs: Long = System.currentTimeMillis()
)

/**
 * Trusted paired devices with directional token tracking:
 * - direction = "OUTBOUND_GRANT": We GRANTED access to this peer to browse our Vault (token validates incoming requests).
 * - direction = "INBOUND_ACCESS": This peer GRANTED access to us so we can browse their Vault (token sent on outgoing requests).
 */
@Entity(tableName = "trusted_peers")
data class TrustedPeerEntity(
    @PrimaryKey val peerKey: String,
    val peerId: String,
    val peerName: String,
    val host: String,
    val port: Int,
    val direction: String,
    val accessMode: String,
    val token: String,
    val expiresAtMs: Long, // 0L = until revoked
    val isRevoked: Boolean = false,
    val pairedAtMs: Long = System.currentTimeMillis()
)

@Dao
interface TransferDao {
    @Query("SELECT * FROM transfer_records ORDER BY timestampMs DESC")
    fun observeAll(): Flow<List<TransferRecordEntity>>

    @Query(
        "SELECT COALESCE(SUM(sizeBytes), 0) FROM transfer_records " +
            "WHERE direction = 'SENT' AND status = 'COMPLETED' AND timestampMs >= :startOfDayMs"
    )
    fun observeTodaySentBytes(startOfDayMs: Long): Flow<Long>

    @Query(
        "SELECT COUNT(*) FROM transfer_records " +
            "WHERE direction = 'SENT' AND status = 'COMPLETED' AND timestampMs >= :startOfDayMs"
    )
    fun observeTodaySentCount(startOfDayMs: Long): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: TransferRecordEntity): Long

    @Query("DELETE FROM transfer_records WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM transfer_records")
    suspend fun clearAll()
}

@Dao
interface VaultDao {
    @Query("SELECT * FROM vault_roots ORDER BY addedAtMs DESC")
    fun observeVaultRoots(): Flow<List<VaultRootEntity>>

    @Query("SELECT * FROM vault_roots ORDER BY addedAtMs DESC")
    suspend fun getVaultRootsOnce(): List<VaultRootEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRoot(root: VaultRootEntity): Long

    @Query("DELETE FROM vault_roots WHERE id = :id")
    suspend fun deleteRootById(id: Long)

    @Query("SELECT * FROM trusted_peers WHERE isRevoked = 0 ORDER BY pairedAtMs DESC")
    fun observeActiveTrustedPeers(): Flow<List<TrustedPeerEntity>>

    @Query("SELECT * FROM trusted_peers WHERE isRevoked = 0 AND direction = 'OUTBOUND_GRANT'")
    suspend fun getActiveGrantsOnce(): List<TrustedPeerEntity>

    @Query("SELECT * FROM trusted_peers WHERE token = :token AND direction = 'OUTBOUND_GRANT' AND isRevoked = 0 LIMIT 1")
    suspend fun findActiveGrantByToken(token: String): TrustedPeerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrustedPeer(peer: TrustedPeerEntity)

    @Query("UPDATE trusted_peers SET isRevoked = 1 WHERE peerKey = :peerKey")
    suspend fun revokeTrustedPeer(peerKey: String)

    @Query("UPDATE trusted_peers SET isRevoked = 1 WHERE token = :token")
    suspend fun revokeByToken(token: String)

    @Query("DELETE FROM vault_roots")
    suspend fun clearAllRoots()

    @Query("UPDATE trusted_peers SET isRevoked = 1 WHERE direction = 'OUTBOUND_GRANT'")
    suspend fun revokeAllOutboundGrants()

    @Query("DELETE FROM trusted_peers WHERE peerKey = :peerKey")
    suspend fun deleteTrustedPeer(peerKey: String)
}

@Database(
    entities = [TransferRecordEntity::class, VaultRootEntity::class, TrustedPeerEntity::class],
    version = 2,
    exportSchema = false
)
abstract class VeloShareDatabase : RoomDatabase() {
    abstract fun transferDao(): TransferDao
    abstract fun vaultDao(): VaultDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vault_roots` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `treeUri` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `isFolder` INTEGER NOT NULL,
                        `itemCountHint` INTEGER NOT NULL,
                        `addedAtMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `trusted_peers` (
                        `peerKey` TEXT NOT NULL,
                        `peerId` TEXT NOT NULL,
                        `peerName` TEXT NOT NULL,
                        `host` TEXT NOT NULL,
                        `port` INTEGER NOT NULL,
                        `direction` TEXT NOT NULL,
                        `accessMode` TEXT NOT NULL,
                        `token` TEXT NOT NULL,
                        `expiresAtMs` INTEGER NOT NULL,
                        `isRevoked` INTEGER NOT NULL,
                        `pairedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`peerKey`)
                    )
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var INSTANCE: VeloShareDatabase? = null

        fun getInstance(context: Context): VeloShareDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VeloShareDatabase::class.java,
                    "veloshare_local.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

class TransferRepository(private val dao: TransferDao) {
    val allTransfers: Flow<List<TransferRecordEntity>> = dao.observeAll()

    fun observeTodaySentBytes(startOfDayMs: Long): Flow<Long> =
        dao.observeTodaySentBytes(startOfDayMs)

    fun observeTodaySentCount(startOfDayMs: Long): Flow<Int> =
        dao.observeTodaySentCount(startOfDayMs)

    suspend fun recordTransfer(
        fileName: String,
        mimeType: String,
        sizeBytes: Long,
        direction: TransferDirection,
        method: TransferMethod,
        peerName: String,
        status: TransferStatus,
        sha256Prefix: String,
        localPathOrUri: String,
        speedBytesPerSec: Double
    ): Long {
        return dao.insert(
            TransferRecordEntity(
                fileName = fileName,
                mimeType = mimeType,
                sizeBytes = sizeBytes,
                direction = direction.name,
                method = method.name,
                peerName = peerName,
                status = status.name,
                sha256Prefix = sha256Prefix,
                localPathOrUri = localPathOrUri,
                speedBytesPerSec = speedBytesPerSec,
                timestampMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun delete(id: Long) = dao.deleteById(id)

    suspend fun clearAll() = dao.clearAll()
}

class VaultRepository(private val dao: VaultDao) {
    val vaultRoots: Flow<List<VaultRootEntity>> = dao.observeVaultRoots()
    val activeTrustedPeers: Flow<List<TrustedPeerEntity>> = dao.observeActiveTrustedPeers()

    suspend fun getVaultRootsOnce(): List<VaultRootEntity> = dao.getVaultRootsOnce()

    suspend fun addVaultRoot(treeUri: String, displayName: String, isFolder: Boolean, countHint: Int): Long =
        dao.insertRoot(
            VaultRootEntity(
                treeUri = treeUri,
                displayName = displayName,
                isFolder = isFolder,
                itemCountHint = countHint
            )
        )

    suspend fun removeVaultRoot(id: Long) = dao.deleteRootById(id)

    suspend fun findActiveGrantByToken(token: String): TrustedPeerEntity? =
        dao.findActiveGrantByToken(token)

    suspend fun upsertTrustedPeer(peer: TrustedPeerEntity) = dao.upsertTrustedPeer(peer)

    suspend fun revokeTrustedPeer(peerKey: String) = dao.revokeTrustedPeer(peerKey)

    suspend fun revokeByToken(token: String) = dao.revokeByToken(token)

    suspend fun revokeAllOutboundGrants() = dao.revokeAllOutboundGrants()

    suspend fun clearAllRoots() = dao.clearAllRoots()

    suspend fun deleteTrustedPeer(peerKey: String) = dao.deleteTrustedPeer(peerKey)
}
