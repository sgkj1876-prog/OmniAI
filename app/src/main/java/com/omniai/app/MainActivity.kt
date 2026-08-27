package com.omniai.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

private val http = OkHttpClient()

data class Msg(val text: String, val user: Boolean)
enum class Lang { AR, EN }
enum class Provider(val id: String, val label: String) { GEMINI("gemini","Gemini"), OPENAI("openai","ChatGPT"), ANTHROPIC("anthropic","Claude"), DEEPSEEK("deepseek","DeepSeek") }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent { OmniAIApp() } }
}

fun userId(ctx: Context): String {
    val p=ctx.getSharedPreferences("omniai",Context.MODE_PRIVATE)
    return p.getString("user_id",null) ?: UUID.randomUUID().toString().also { p.edit().putString("user_id",it).apply() }
}

suspend fun api(ctx: Context, path: String, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
    val req=Request.Builder().url(BuildConfig.API_BASE_URL.trimEnd('/')+path).header("X-OmniAI-User",userId(ctx)).post(body.toString().toRequestBody("application/json".toMediaType())).build()
    http.newCall(req).execute().use { r -> val text=r.body?.string().orEmpty(); if(!r.isSuccessful) error(JSONObject(text.ifBlank{"{\"error\":\"HTTP ${r.code}\"}"}).optString("error")); JSONObject(text) }
}

suspend fun uploadFile(ctx: Context, file: File, prompt: String): String = withContext(Dispatchers.IO) {
    val part=file.asRequestBody("application/octet-stream".toMediaType())
    val body=MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("prompt",prompt).addFormDataPart("file",file.name,part).build()
    val req=Request.Builder().url(BuildConfig.API_BASE_URL.trimEnd('/')+"/v1/chat/upload").header("X-OmniAI-User",userId(ctx)).post(body).build()
    http.newCall(req).execute().use { r -> val text=r.body?.string().orEmpty(); if(!r.isSuccessful) error(JSONObject(text).optString("error","Upload failed")); JSONObject(text).optString("text") }
}

@Composable fun OmniAIApp(){
    var lang by remember { mutableStateOf(Lang.AR) }
    var screen by remember { mutableStateOf("chat") }
    val ar=lang==Lang.AR
    MaterialTheme(colorScheme=darkColorScheme(primary=Color(0xFF8B6CFF),secondary=Color(0xFF6ED7FF))){
        Scaffold(bottomBar={ NavigationBar {
            NavigationBarItem(screen=="chat",{screen="chat"},{Icon(Icons.Default.Chat,null)},{Text(if(ar)"الدردشة" else "Chat")})
            NavigationBarItem(screen=="code",{screen="code"},{Icon(Icons.Default.Code,null)},{Text(if(ar)"الكود" else "Code")})
            NavigationBarItem(screen=="media",{screen="media"},{Icon(Icons.Default.AutoAwesome,null)},{Text(if(ar)"الوسائط" else "Media")})
            NavigationBarItem(screen=="settings",{screen="settings"},{Icon(Icons.Default.Settings,null)},{Text(if(ar)"الإعدادات" else "Settings")})
        }}){p-> Box(Modifier.padding(p)){ when(screen){"chat"->Chat(ar);"code"->CodeStudio(ar);"media"->Media(ar);else->Settings(ar){lang=if(ar)Lang.EN else Lang.AR}} } }
    }
}

@Composable fun Header(ar:Boolean,title:String){ Row(Modifier.fillMaxWidth().padding(16.dp),Arrangement.SpaceBetween,Alignment.CenterVertically){Column{Text("OmniAI",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold);Text(title,color=MaterialTheme.colorScheme.onSurfaceVariant)};Icon(Icons.Default.AutoAwesome,null)} }

@Composable fun ProviderMenu(provider:Provider,onChange:(Provider)->Unit){ var open by remember{mutableStateOf(false)}; Box{OutlinedButton({open=true}){Text(provider.label)};DropdownMenu(open,{open=false}){Provider.values().forEach{DropdownMenuItem({Text(it.label)},{onChange(it);open=false})}}} }

@Composable fun Chat(ar:Boolean){
    val ctx=LocalContext.current; val scope=rememberCoroutineScope(); var provider by remember{mutableStateOf(Provider.GEMINI)}; var input by remember{mutableStateOf("")}; var busy by remember{mutableStateOf(false)}; var err by remember{mutableStateOf("")};
    var msgs by remember{mutableStateOf(listOf(Msg(if(ar)"مرحبًا! أنا OmniAI. اختر النموذج واكتب طلبك." else "Hello! I'm OmniAI. Choose a model and ask anything.",false)))}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri-> if(uri!=null){scope.launch{busy=true;try{val f=File(ctx.cacheDir,"upload_${System.currentTimeMillis()}");ctx.contentResolver.openInputStream(uri)!!.use{inp->f.outputStream().use{out->inp.copyTo(out)}};msgs=msgs+Msg(if(ar)"📎 ملف مرفق" else "📎 File attached",true)+Msg(uploadFile(ctx,f,if(ar)"حلل الملف وأجبني." else "Analyze this file and answer me."),false);f.delete()}catch(e:Exception){err=e.message.orEmpty()}finally{busy=false}}}}
    Column(Modifier.fillMaxSize()){
        Header(ar,if(ar)"محادثة ذكية" else "AI Chat")
        Row(Modifier.padding(horizontal=12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){ProviderMenu(provider){provider=it}; if(busy)CircularProgressIndicator(Modifier.size(22.dp))}
        if(err.isNotBlank())Text(err,Modifier.padding(12.dp),color=MaterialTheme.colorScheme.error)
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){items(msgs){m->Surface(shape=RoundedCornerShape(18.dp),color=if(m.user)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,modifier=Modifier.fillMaxWidth().padding(if(m.user)PaddingValues(start=45.dp) else PaddingValues(end=18.dp))){Text(m.text,Modifier.padding(14.dp))}}}
        Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically){IconButton({picker.launch("*/*")}){Icon(Icons.Default.AttachFile,null)};OutlinedTextField(input,{input=it},Modifier.weight(1f),placeholder={Text(if(ar)"اكتب رسالتك..." else "Type a message...")},maxLines=5);IconButton({if(input.isNotBlank()&&!busy){val q=input;input="";msgs=msgs+Msg(q,true);scope.launch{busy=true;try{val h=JSONArray();msgs.dropLast(1).takeLast(20).forEach{m->h.put(JSONObject().put("role",if(m.user)"user" else "assistant").put("content",m.text))};h.put(JSONObject().put("role","user").put("content",q));val r=api(ctx,"/v1/chat",JSONObject().put("provider",provider.id).put("messages",h));msgs=msgs+Msg(r.optString("text",""),false)}catch(e:Exception){err=e.message.orEmpty()}finally{busy=false}}}}){Icon(Icons.Default.Send,null)}}
    }
}

@Composable fun CodeStudio(ar:Boolean){
    val ctx=LocalContext.current;val scope=rememberCoroutineScope();var lang by remember{mutableStateOf("python")};var req by remember{mutableStateOf("")};var out by remember{mutableStateOf("")};var remaining by remember{mutableIntStateOf(70)};var busy by remember{mutableStateOf(false)};var err by remember{mutableStateOf("")}
    Column(Modifier.fillMaxSize().padding(16.dp)){Header(ar,"AI Code Studio");Text(if(ar)"المتبقي اليوم: $remaining / 70" else "Remaining: $remaining / 70");Spacer(Modifier.height(12.dp));Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){FilterChip(lang=="python",{lang="python"},label={Text("Python")});FilterChip(lang=="cpp",{lang="cpp"},label={Text("C++")})};Spacer(Modifier.height(12.dp));OutlinedTextField(req,{req=it},Modifier.fillMaxWidth().weight(1f),label={Text(if(ar)"اطلب الكود أو الأداة" else "Describe the code or tool")});Button({if(req.isNotBlank()&&!busy){busy=true;err="";scope.launch{try{val r=api(ctx,"/v1/code",JSONObject().put("language",lang).put("request",req).put("provider","deepseek"));out=r.optString("text");remaining=r.optInt("remaining",remaining)}catch(e:Exception){err=e.message.orEmpty()}finally{busy=false}}}},Modifier.fillMaxWidth()){Text(if(busy)"..." else if(ar)"توليد الكود" else "Generate code")};if(err.isNotBlank())Text(err,color=MaterialTheme.colorScheme.error,modifier=Modifier.padding(8.dp));if(out.isNotBlank())Surface(Modifier.fillMaxWidth().padding(top=12.dp),shape=RoundedCornerShape(14.dp),color=MaterialTheme.colorScheme.surfaceVariant){Text(out,Modifier.padding(12.dp))}}
}

@Composable fun Media(ar:Boolean){val ctx=LocalContext.current;val scope=rememberCoroutineScope();var prompt by remember{mutableStateOf("")};var videoSeconds by remember{mutableIntStateOf(30)};var imageResult by remember{mutableStateOf("")};var videoResult by remember{mutableStateOf("")};var remaining by remember{mutableIntStateOf(50)};var busy by remember{mutableStateOf(false)};var err by remember{mutableStateOf("")};Column(Modifier.fillMaxSize().padding(16.dp)){Header(ar,if(ar)"الصور والفيديو" else "Images & Video");OutlinedTextField(prompt,{prompt=it},Modifier.fillMaxWidth(),label={Text(if(ar)"وصف الصورة/الفيديو" else "Image/video prompt")});Spacer(Modifier.height(10.dp));Button({if(prompt.isNotBlank()){busy=true;scope.launch{try{val r=api(ctx,"/v1/image",JSONObject().put("prompt",prompt).put("provider","openai"));imageResult=r.optString("imageBase64").take(30).let{"Image generated (${it.length} chars preview)" )}catch(e:Exception){err=e.message.orEmpty()}finally{busy=false}}}},Modifier.fillMaxWidth()){Text(if(ar)"توليد صورة" else "Generate image")};Spacer(Modifier.height(18.dp));Text(if(ar)"الفيديو: $remaining / 50 متبقٍ • 30–60 ثانية" else "Video: $remaining / 50 remaining • 30–60 seconds");Row(verticalAlignment=Alignment.CenterVertically){Text("$videoSeconds s");Slider(videoSeconds.toFloat(),{videoSeconds=it.toInt().coerceIn(30,60)},valueRange=30f..60f)};Button({if(prompt.isNotBlank()&&!busy){busy=true;scope.launch{try{val r=api(ctx,"/v1/video",JSONObject().put("prompt",prompt).put("seconds",videoSeconds));remaining=r.optInt("remaining",remaining);videoResult=r.optString("message")}catch(e:Exception){err=e.message.orEmpty()}finally{busy=false}}}},Modifier.fillMaxWidth()){Text(if(busy)"..." else if(ar)"إنشاء فيديو" else "Generate video")};if(imageResult.isNotBlank())Text(imageResult,Modifier.padding(8.dp));if(videoResult.isNotBlank())Text(videoResult,Modifier.padding(8.dp));if(err.isNotBlank())Text(err,color=MaterialTheme.colorScheme.error,modifier=Modifier.padding(8.dp))}}

@Composable fun Settings(ar:Boolean,toggle:()->Unit){Column(Modifier.fillMaxSize().padding(16.dp)){Header(ar,if(ar)"الإعدادات" else "Settings");ListItem({Text(if(ar)"اللغة" else "Language")},{Text(if(ar)"العربية" else "English")},{Button(toggle){Text(if(ar)"English" else "العربية")}});ListItem({Text(if(ar)"الحدود" else "Limits")},{Text(if(ar)"70 كود + 50 فيديو لكل نافذة 24 ساعة" else "70 code + 50 videos per 24-hour window")});ListItem({Text("OmniAI Backend")},{Text(BuildConfig.API_BASE_URL)})}}
