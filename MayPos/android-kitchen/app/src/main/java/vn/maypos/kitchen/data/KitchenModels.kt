package vn.maypos.kitchen.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class KitchenItem(
    @SerialName("ma_mon") val code: String,
    @SerialName("ten_mon") val name: String,
    @SerialName("so_luong") val quantity: Int,
)

@Serializable
data class KitchenOrder(
    @SerialName("ma_don") val code: String,
    @SerialName("ghi_chu") val note: String,
    @SerialName("trang_thai") val status: String,
    @SerialName("thanh_toan_luc") val paidAt: String,
    @SerialName("bep_nhan_luc") val receivedAt: String? = null,
    @SerialName("bep_xong_luc") val doneAt: String? = null,
    @SerialName("ket_thuc_luc") val endedAt: String? = null,
    @SerialName("phien_ban") val version: Long,
    @SerialName("mon") val items: List<KitchenItem>,
)

@Serializable
data class KitchenProgress(
    @SerialName("ma_don") val code: String,
    @SerialName("bep_nhan_luc") val receivedAt: String? = null,
    @SerialName("bep_xong_luc") val doneAt: String? = null,
    @SerialName("ket_thuc_luc") val endedAt: String? = null,
    @SerialName("phien_ban") val version: Long,
)

enum class LiveConnection { DISCONNECTED, CONNECTING, CONNECTED }

// Never retain an SDK throwable as the cause: SDK exceptions can include request headers/JWTs.
class KitchenException(message: String, val needsLogin: Boolean = false) : RuntimeException(message)
