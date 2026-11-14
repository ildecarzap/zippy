package com.cobrix.pocket.utils

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.*

/**
 * Gestor oficial de compras y suscripciones de Google Play Billing.
 * Habilitado para países que utilizan Play Store Billing (Colombia y Argentina).
 */
class PlayBillingManager(private val context: Context) : PurchasesUpdatedListener {

    companion object {
        private const val TAG = "PlayBillingManager"
        const val SUBSCRIPTION_PRODUCT_ID = "zeasy_pro_monthly"

        @Volatile
        private var instance: PlayBillingManager? = null

        fun getInstance(context: Context): PlayBillingManager {
            return instance ?: synchronized(this) {
                instance ?: PlayBillingManager(context.applicationContext).also { instance = it }
            }
        }
    }

    private var billingClient: BillingClient = BillingClient.newBuilder(context)
        .setListener(this)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .build()

    var productDetails: ProductDetails? = null
        private set

    var formattedPrice: String? = null
        private set

    var onPurchaseSuccess: (() -> Unit)? = null
    var onPurchaseFailed: ((String) -> Unit)? = null
    var onPriceLoaded: ((String) -> Unit)? = null

    private var isConnecting = false

    fun startConnection(onConnected: (() -> Unit)? = null) {
        if (billingClient.isReady) {
            queryProductDetails()
            queryActivePurchases()
            onConnected?.invoke()
            return
        }

        if (isConnecting) return
        isConnecting = true

        billingClient.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(billingResult: BillingResult) {
                isConnecting = false
                if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    Log.i(TAG, "✅ Conexión con Google Play Billing establecida con éxito.")
                    queryProductDetails()
                    queryActivePurchases()
                    onConnected?.invoke()
                } else {
                    Log.w(TAG, "⚠️ Error al conectar con Google Play Billing: ${billingResult.debugMessage} (Código ${billingResult.responseCode})")
                }
            }

            override fun onBillingServiceDisconnected() {
                isConnecting = false
                Log.w(TAG, "🔌 Servicio de Google Play Billing desconectado.")
            }
        })
    }

    fun queryProductDetails() {
        if (!billingClient.isReady) {
            startConnection { queryProductDetails() }
            return
        }

        val productList = listOf(
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(SUBSCRIPTION_PRODUCT_ID)
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
        )

        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(productList)
            .build()

        billingClient.queryProductDetailsAsync(params) { billingResult, productDetailsList ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                val details = productDetailsList.firstOrNull { it.productId == SUBSCRIPTION_PRODUCT_ID }
                if (details != null) {
                    productDetails = details
                    val offer = details.subscriptionOfferDetails?.firstOrNull()
                    val pricingPhase = offer?.pricingPhases?.pricingPhaseList?.firstOrNull()
                    val price = pricingPhase?.formattedPrice
                    if (price != null) {
                        formattedPrice = price
                        Log.i(TAG, "💰 Precio localizado de suscripción Google Play: $price")
                        onPriceLoaded?.invoke(price)
                    }
                } else {
                    Log.w(TAG, "⚠️ Producto $SUBSCRIPTION_PRODUCT_ID no encontrado en Google Play Console.")
                }
            } else {
                Log.w(TAG, "⚠️ Error al consultar producto $SUBSCRIPTION_PRODUCT_ID: ${billingResult.debugMessage}")
            }
        }
    }

    fun launchSubscriptionFlow(activity: Activity, onError: (String) -> Unit) {
        if (!billingClient.isReady) {
            startConnection {
                launchSubscriptionFlow(activity, onError)
            }
            return
        }

        val details = productDetails
        if (details == null) {
            onError("Conectando con Google Play Store... Si acabas de abrir la app, intenta en 3 segundos.")
            queryProductDetails()
            return
        }

        val offerToken = details.subscriptionOfferDetails?.firstOrNull()?.offerToken ?: ""
        val productDetailsParamsList = listOf(
            BillingFlowParams.ProductDetailsParams.newBuilder()
                .setProductDetails(details)
                .setOfferToken(offerToken)
                .build()
        )

        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(productDetailsParamsList)
            .build()

        val responseCode = billingClient.launchBillingFlow(activity, flowParams).responseCode
        if (responseCode != BillingClient.BillingResponseCode.OK) {
            onError("No se pudo iniciar el proceso de compra de Google Play (Código $responseCode).")
        }
    }

    override fun onPurchasesUpdated(billingResult: BillingResult, purchases: MutableList<Purchase>?) {
        if (billingResult.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) {
            for (purchase in purchases) {
                handlePurchase(purchase)
            }
        } else if (billingResult.responseCode == BillingClient.BillingResponseCode.USER_CANCELED) {
            Log.d(TAG, "Compra cancelada por el usuario.")
            onPurchaseFailed?.invoke("Operación cancelada.")
        } else {
            Log.w(TAG, "Fallo al procesar compra: ${billingResult.debugMessage}")
            onPurchaseFailed?.invoke(billingResult.debugMessage.ifEmpty { "Error en Google Play Billing" })
        }
    }

    private fun handlePurchase(purchase: Purchase) {
        if (purchase.purchaseState == Purchase.PurchaseState.PURCHASED) {
            if (!purchase.isAcknowledged) {
                val acknowledgePurchaseParams = AcknowledgePurchaseParams.newBuilder()
                    .setPurchaseToken(purchase.purchaseToken)
                    .build()

                billingClient.acknowledgePurchase(acknowledgePurchaseParams) { billingResult ->
                    if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                        Log.i(TAG, "✅ Suscripción de Google Play confirmada (acknowledged) exitosamente.")
                        PlanCapabilityManager.setGooglePlaySubscription(context, purchase.purchaseToken, purchase.orderId)
                        onPurchaseSuccess?.invoke()
                    } else {
                        Log.w(TAG, "⚠️ No se pudo confirmar la compra en Google Play: ${billingResult.debugMessage}")
                    }
                }
            } else {
                PlanCapabilityManager.setGooglePlaySubscription(context, purchase.purchaseToken, purchase.orderId)
                onPurchaseSuccess?.invoke()
            }
        }
    }

    fun queryActivePurchases(onFinished: ((Boolean) -> Unit)? = null) {
        if (!billingClient.isReady) {
            startConnection { queryActivePurchases(onFinished) }
            return
        }

        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.SUBS)
            .build()

        billingClient.queryPurchasesAsync(params) { billingResult, purchases ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                val activeSubscription = purchases.firstOrNull { p ->
                    p.products.contains(SUBSCRIPTION_PRODUCT_ID) &&
                        p.purchaseState == Purchase.PurchaseState.PURCHASED
                }

                if (activeSubscription != null) {
                    Log.i(TAG, "⭐ Suscripción activa encontrada en Google Play Store.")
                    if (!activeSubscription.isAcknowledged) {
                        handlePurchase(activeSubscription)
                    } else {
                        PlanCapabilityManager.setGooglePlaySubscription(context, activeSubscription.purchaseToken, activeSubscription.orderId)
                    }
                    onFinished?.invoke(true)
                } else {
                    onFinished?.invoke(false)
                }
            } else {
                onFinished?.invoke(false)
            }
        }
    }
}

