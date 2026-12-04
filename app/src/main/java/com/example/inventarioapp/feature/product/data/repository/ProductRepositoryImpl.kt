package com.example.inventarioapp.feature.product.data.repository

import android.util.Log
import com.example.inventarioapp.feature.product.data.local.ProductDao
import com.example.inventarioapp.feature.product.data.mapper.toDomain
import com.example.inventarioapp.feature.product.data.mapper.toDto
import com.example.inventarioapp.feature.product.data.mapper.toEntity
import com.example.inventarioapp.feature.product.data.remote.FirestoreProductDataSource
import com.example.inventarioapp.feature.product.domain.model.Product
import com.example.inventarioapp.feature.product.domain.repository.ProductRepository
import com.example.inventarioapp.feature.product.domain.repository.SyncReport
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

class ProductRepositoryImpl @Inject constructor(
    private val dao: ProductDao,
    private val remote: FirestoreProductDataSource,
    private val auth: FirebaseAuth
) : ProductRepository {

    private val syncMutex = Mutex()

    private fun currentUserId(): String =
        auth.currentUser?.uid ?: "offline_guest_user"

    override fun observeProducts(): Flow<List<Product>> {
        val uid = currentUserId()
        return dao.observeVisible(uid).map { rows -> rows.map { it.toDomain() } }
    }

    override suspend fun findById(id: String): Product? {
        val uid = currentUserId()
        return dao.find(id)
            ?.takeIf { it.ownerUid == uid && !it.isDeleted }
            ?.toDomain()
    }

    override suspend fun save(product: Product) {
        val uid = currentUserId()
        dao.upsert(
            product.copy(updatedAt = System.currentTimeMillis()).toEntity(uid)
        )
    }

    override suspend fun delete(id: String) {
        val uid = currentUserId()
        val current = dao.find(id)?.takeIf { it.ownerUid == uid } ?: return
        dao.upsert(
            current.copy(
                isDeleted = true,
                pending = true,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    override suspend fun syncNow(): SyncReport = syncMutex.withLock {
        val uid = currentUserId()
        Log.d("SYNC_TEST", "syncNow started for user $uid (auth user: ${auth.currentUser?.uid})")

        var uploaded = 0
        val pendingList = dao.getPending(uid)
        Log.d("SYNC_TEST", "Found ${pendingList.size} pending items to upload for user $uid")
        for (local in pendingList) {
            try {
                Log.d("SYNC_TEST", "Attempting push for local product ${local.id} (${local.name})")
                remote.push(uid, local.toDto())
                dao.markSynced(local.id, local.updatedAt)
                uploaded++
                Log.d("SYNC_TEST", "Successfully pushed and marked synced product ${local.id}")
            } catch (e: Exception) {
                val firestoreEx = e as? FirebaseFirestoreException
                val isPermissionDenied = firestoreEx?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                if (isPermissionDenied && auth.currentUser == null) {
                    Log.w("SYNC_TEST", "SYNC_TEST_GUEST_NOTICE: Push to path users/$uid/products/${local.id} skipped due to unauthenticated guest mode (Firestore rules require auth). Data remains safe in local Room DB.")
                } else {
                    Log.e("SYNC_TEST", "Error pushing product ${local.id}", e)
                    throw e
                }
            }
        }

        try {
            Log.d("SYNC_TEST", "Fetching cloud items for user $uid")
            val cloudItems = remote.fetchFromServer(uid)
            Log.d("SYNC_TEST", "Fetched ${cloudItems.size} items from cloud")
            for (dto in cloudItems) {
                val cloud = dto.toEntity(uid)
                val local = dao.find(cloud.id)
                if (local?.pending == true) {
                    Log.d("SYNC_TEST", "Skipping cloud update for local pending product ${cloud.id}")
                    continue
                }
                if (local == null || cloud.updatedAt > local.updatedAt) {
                    dao.upsert(cloud)
                    Log.d("SYNC_TEST", "Upserted cloud product ${cloud.id} into local db")
                }
            }
            val report = SyncReport(uploaded = uploaded, downloaded = cloudItems.size)
            Log.d("SYNC_TEST", "syncNow completed successfully: uploaded=$uploaded, downloaded=${cloudItems.size}")
            report
        } catch (e: Exception) {
            val firestoreEx = e as? FirebaseFirestoreException
            val isPermissionDenied = firestoreEx?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
            if (isPermissionDenied && auth.currentUser == null) {
                Log.w("SYNC_TEST", "SYNC_TEST_GUEST_NOTICE: Fetch from cloud skipped due to unauthenticated guest mode. Returning local report.")
                SyncReport(uploaded = uploaded, downloaded = 0)
            } else {
                Log.e("SYNC_TEST", "Error fetching/merging cloud items during syncNow", e)
                throw e
            }
        }
    }

    override suspend fun seedInitialProductsIfNeeded() {
        val uid = currentUserId()
        if (dao.countProducts(uid) == 0) {
            val now = System.currentTimeMillis()
            val initial = listOf(
                com.example.inventarioapp.feature.product.data.local.ProductEntity(
                    id = "$uid-prod-1",
                    ownerUid = uid,
                    name = "Laptop HP ProBook",
                    description = "Core i5 11va Gen, 16GB RAM, 512GB SSD",
                    priceCop = 2850000L,
                    quantity = 8,
                    updatedAt = now,
                    pending = true,
                    isDeleted = false
                ),
                com.example.inventarioapp.feature.product.data.local.ProductEntity(
                    id = "$uid-prod-2",
                    ownerUid = uid,
                    name = "Teclado Mecánico RGB",
                    description = "Switches Red, formato TKL en español",
                    priceCop = 240000L,
                    quantity = 15,
                    updatedAt = now,
                    pending = true,
                    isDeleted = false
                ),
                com.example.inventarioapp.feature.product.data.local.ProductEntity(
                    id = "$uid-prod-3",
                    ownerUid = uid,
                    name = "Monitor LG 27 pulgadas",
                    description = "Resolución Full HD IPS, 75Hz",
                    priceCop = 780000L,
                    quantity = 5,
                    updatedAt = now,
                    pending = true,
                    isDeleted = false
                ),
                com.example.inventarioapp.feature.product.data.local.ProductEntity(
                    id = "$uid-prod-4",
                    ownerUid = uid,
                    name = "Mouse Inalámbrico Ergonómico",
                    description = "Sensor óptico de alta precisión con USB",
                    priceCop = 95000L,
                    quantity = 25,
                    updatedAt = now,
                    pending = true,
                    isDeleted = false
                ),
                com.example.inventarioapp.feature.product.data.local.ProductEntity(
                    id = "$uid-prod-5",
                    ownerUid = uid,
                    name = "Silla Ergonómica de Oficina",
                    description = "Soporte lumbar ajustable y reclinable",
                    priceCop = 550000L,
                    quantity = 4,
                    updatedAt = now,
                    pending = true,
                    isDeleted = false
                )
            )
            initial.forEach { dao.upsert(it) }
        }
    }
}
