package vn.maypos.kitchen.config

import android.content.Context
import org.json.JSONObject
import java.net.URI

data class KitchenConfig(
    val supabaseUrl: String,
    val publishableKey: String,
    val kitchenEmail: String,
) {
    init {
        val uri = URI(supabaseUrl)
        require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null &&
            uri.query == null && uri.fragment == null && (uri.path.isNullOrEmpty() || uri.path == "/")) {
            "Cấu hình Supabase phải là địa chỉ HTTPS gốc của project."
        }
        require(publishableKey.startsWith("sb_publishable_") && publishableKey.none(Char::isWhitespace)) {
            "Chỉ sử dụng publishable key, không dùng secret/service_role trong ứng dụng."
        }
        require(kitchenEmail.isNotBlank()) { "Thiếu email tài khoản bếp trong cấu hình công khai." }
    }

    companion object {
        fun load(context: Context): KitchenConfig {
            val source = context.assets.open("client-config.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val config = JSONObject(source)
            return KitchenConfig(
                supabaseUrl = config.getString("supabaseUrl").trimEnd('/'),
                publishableKey = config.getString("publishableKey"),
                kitchenEmail = config.getJSONObject("accounts").getString("kitchen"),
            )
        }
    }
}
