package com.example.inventarioapp.feature.product.data.remote

import android.util.Log
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import javax.inject.Inject

/** Única clase que conoce las rutas de la colección de Firestore */
class FirestoreProductDataSource @Inject constructor(
    private val db: FirebaseFirestore
) {
    private fun products(uid: String) =
        db.collection("users").document(uid).collection("products")

    suspend fun push(uid: String, dto: ProductDto) {
        val databaseName = "ai-studio-android-inventar-fba8463a-f88c-4941-9b8a-ca8a7dc145b6"
        val collection = "users/$uid/products"
        val documentId = dto.id
        val path = "$collection/$documentId"

        Log.d("SYNC_TEST", "SYNC_TEST_DETAIL -> databaseName='$databaseName', collection='$collection', documentId='$documentId', path='$path', dto=$dto")
        try {
            val data = mapOf(
                "id" to dto.id,
                "name" to dto.name,
                "description" to dto.description,
                "priceCop" to dto.priceCop,
                "quantity" to dto.quantity,
                "updatedAt" to FieldValue.serverTimestamp(),
                "isDeleted" to dto.isDeleted
            )
            products(uid).document(dto.id).set(data).await()
            Log.d("SYNC_TEST", "SYNC_TEST_SUCCESS -> databaseName='$databaseName', collection='$collection', documentId='$documentId' successfully written.")
        } catch (e: CancellationException) {
            Log.w("SYNC_TEST", "SYNC_TEST_CANCELLED -> databaseName='$databaseName', collection='$collection', documentId='$documentId'")
            throw e
        } catch (e: Exception) {
            val firestoreCode = (e as? FirebaseFirestoreException)?.code
            Log.e("SYNC_TEST", "SYNC_TEST_ERROR -> databaseName='$databaseName', collection='$collection', documentId='$documentId', path='$path', firestoreCode=$firestoreCode, exceptionClass=${e.javaClass.name}, message=${e.message}", e)
            handleFirestoreError(e, OperationType.WRITE, path)
            throw e
        }
    }

    suspend fun fetchFromServer(uid: String): List<ProductDto> {
        val path = "users/$uid/products"
        Log.d("SYNC_TEST", "FirestoreProductDataSource.fetchFromServer: starting fetch from path $path")
        return try {
            val docs = products(uid).get(Source.SERVER).await().documents
            Log.d("SYNC_TEST", "FirestoreProductDataSource.fetchFromServer: retrieved ${docs.size} documents from $path")
            docs.mapNotNull { doc ->
                val id = doc.getString("id")?.takeIf { it.isNotBlank() } ?: doc.id
                val serverMillis = doc.getTimestamp(
                    "updatedAt",
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )?.toDate()?.time ?: 0L
                ProductDto(
                    id = id,
                    name = doc.getString("name").orEmpty(),
                    description = doc.getString("description").orEmpty(),
                    priceCop = doc.getLong("priceCop") ?: 0L,
                    quantity = (doc.getLong("quantity") ?: 0L).toInt(),
                    updatedAt = serverMillis,
                    isDeleted = doc.getBoolean("isDeleted") ?: false
                )
            }.also {
                Log.d("SYNC_TEST", "FirestoreProductDataSource.fetchFromServer: successfully mapped ${it.size} product DTOs")
            }
        } catch (e: CancellationException) {
            Log.w("SYNC_TEST", "FirestoreProductDataSource.fetchFromServer: cancelled for path $path")
            throw e
        } catch (e: Exception) {
            Log.e("SYNC_TEST", "FirestoreProductDataSource.fetchFromServer: failed for path $path", e)
            handleFirestoreError(e, OperationType.LIST, path)
            throw e
        }
    }
}
