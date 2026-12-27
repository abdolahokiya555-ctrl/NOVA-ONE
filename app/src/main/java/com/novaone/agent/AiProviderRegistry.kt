package com.novaone.agent

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class AiProvider(val id:String,val label:String,val baseUrl:String,val defaultModel:String,val needsKey:Boolean,val protocol:String="openai") {
 ON_DEVICE("on_device","النموذج المحلي","","",false),
 OPENAI("openai","OpenAI","https://api.openai.com/v1","gpt-4o-mini",true),
 GOOGLE("google","Google Gemini","https://generativelanguage.googleapis.com","gemini-2.5-flash",true,"gemini"),
 OPENROUTER("openrouter","OpenRouter","https://openrouter.ai/api/v1","google/gemini-2.5-flash",true),
 DEEPSEEK("deepseek","DeepSeek","https://api.deepseek.com/v1","deepseek-chat",true),
 VERCEL("vercel","Vercel AI Gateway","https://ai-gateway.vercel.sh/v1","google/gemini-2.5-flash",true),
 OLLAMA("ollama","Ollama / OpenAI-compatible","http://127.0.0.1:11434/v1","qwen2.5:3b",false),
 CUSTOM("custom","خادم OpenAI-compatible","","",false);
 companion object { fun fromId(id:String)=values().firstOrNull{it.id==id}?:ON_DEVICE }
}

data class AiProviderSettings(val provider:AiProvider=AiProvider.ON_DEVICE,val baseUrl:String="",val model:String="",val apiKey:String="")

object AiProviderConfigStore {
 private const val PREFS="nova_ai_provider"
 private const val ALIAS="nova_provider_key_v1"
 fun load(context:Context):AiProviderSettings {
  val p=context.getSharedPreferences(PREFS,Context.MODE_PRIVATE)
  val provider=AiProvider.fromId(p.getString("provider",AiProvider.ON_DEVICE.id).orEmpty())
  val secret=p.getString("secret","").orEmpty().let{if(it.isBlank()) "" else runCatching{decrypt(it)}.getOrDefault("")}
  return AiProviderSettings(provider,p.getString("base_url",provider.baseUrl).orEmpty(),p.getString("model",provider.defaultModel).orEmpty(),secret)
 }
 fun save(context:Context,s:AiProviderSettings) {
  require(s.provider==AiProvider.ON_DEVICE || s.model.isNotBlank()) { "اسم النموذج مطلوب." }
  val base=s.baseUrl.trim().trimEnd('/')
  if(s.provider!=AiProvider.ON_DEVICE) validateUrl(base)
  val key=s.apiKey.trim()
  require(!s.provider.needsKey || key.isNotBlank()) { "مفتاح API مطلوب لهذا المزوّد." }
  val encrypted=if(key.isBlank()) "" else encrypt(key)
  context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putString("provider",s.provider.id).putString("base_url",base).putString("model",s.model.trim()).putString("secret",encrypted).apply()
 }
 private fun validateUrl(value:String) {
  val uri = runCatching { URI(value) }.getOrNull() ?: throw IllegalArgumentException("عنوان الخدمة غير صالح.")
  val host = uri.host?.lowercase().orEmpty()
  val secure = uri.scheme == "https"
  val local = uri.scheme == "http" && (
   host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2" ||
   host.startsWith("10.") || host.startsWith("192.168.") ||
   Regex("^172\\.(1[6-9]|2[0-9]|3[01])\\..+").matches(host)
  )
  require((secure || local) && host.isNotBlank() && uri.userInfo == null && value.length <= 500) {
   "استعمل HTTPS، أو عنوان شبكة محلية خاصاً. لا تُرسل مفاتيحك عبر HTTP عام."
  }
  require(uri.query == null && uri.fragment == null) { "عنوان الخدمة لا يجب أن يحتوي query أو fragment." }
 }

 private fun secretKey():SecretKey {
  val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
  (store.getKey(ALIAS,null) as? SecretKey)?.let{return it}
  val gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore")
  gen.init(KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build())
  return gen.generateKey()
 }
 private fun encrypt(value:String):String {
  val c=Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE,secretKey())
  return Base64.encodeToString(c.iv+c.doFinal(value.toByteArray(Charsets.UTF_8)),Base64.NO_WRAP)
 }
 private fun decrypt(value:String):String {
  val bytes=Base64.decode(value,Base64.NO_WRAP); require(bytes.size>12)
  val c=Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE,secretKey(),GCMParameterSpec(128,bytes.copyOfRange(0,12)))
  return c.doFinal(bytes.copyOfRange(12,bytes.size)).toString(Charsets.UTF_8)
 }
}

object AiProviderClient {
 suspend fun reply(context:Context,message:String):String=withContext(Dispatchers.IO) {
  val s=AiProviderConfigStore.load(context)
  require(s.provider!=AiProvider.ON_DEVICE && s.model.isNotBlank())
  val url=if(s.provider.protocol=="gemini") s.baseUrl.trimEnd('/')+"/v1beta/models/"+s.model+":generateContent?key="+s.apiKey else (if(s.baseUrl.endsWith("/chat/completions")) s.baseUrl else s.baseUrl.trimEnd('/')+"/chat/completions")
  val c=URL(url).openConnection() as HttpURLConnection
  try {
   c.requestMethod="POST"; c.connectTimeout=15000; c.readTimeout=90000; c.doOutput=true; c.setRequestProperty("Content-Type","application/json")
   if(s.provider.protocol!="gemini" && s.apiKey.isNotBlank()) c.setRequestProperty("Authorization","Bearer "+s.apiKey)
   val body=if(s.provider.protocol=="gemini") JSONObject().put("contents",org.json.JSONArray().put(JSONObject().put("parts",org.json.JSONArray().put(JSONObject().put("text",message))))).toString() else JSONObject().put("model",s.model).put("messages",org.json.JSONArray().put(JSONObject().put("role","user").put("content",message))).put("stream",false).toString()
   c.outputStream.use{it.write(body.toByteArray(Charsets.UTF_8))}
   val code=c.responseCode; val raw=(if(code in 200..299)c.inputStream else c.errorStream)?.bufferedReader()?.use{it.readText()}.orEmpty()
   check(code in 200..299) { "فشل المزوّد HTTP $code: "+raw.take(500) }
   val json=JSONObject(raw)
   val answer=if(s.provider.protocol=="gemini") json.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")?.optJSONObject(0)?.optString("text").orEmpty() else json.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty()
   answer.trim().ifBlank{"المزوّد رجّع جواباً فارغاً."}
  } finally { c.disconnect() }
 }
}
