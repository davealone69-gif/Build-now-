package com.davealone69.githubboss.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.davealone69.githubboss.data.BuildDiagnostics
import com.davealone69.githubboss.data.BuildFinding
import com.davealone69.githubboss.data.KnowledgeLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun BuildDoctorPanel(jobId:String?,onFetchLog:suspend(String)->String){
 val context=LocalContext.current
 val scope= rememberCoroutineScope()
 var log by remember{mutableStateOf("")}
 var message by remember{mutableStateOf("")}
 var guide by remember{mutableStateOf("")}
 var busy by remember{mutableStateOf(false)}
 var findings by remember{mutableStateOf<List<BuildFinding>>(emptyList())}
 LaunchedEffect(Unit){guide=withContext(Dispatchers.IO){KnowledgeLibrary(context.applicationContext).load()}}
 Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
  HorizontalDivider()
  Text("Build Doctor",style=MaterialTheme.typography.titleLarge)
  Text("Offline, evidence-based diagnosis. It does not edit project files or claim an automatic repair.",style=MaterialTheme.typography.bodySmall)
  if(!jobId.isNullOrBlank())Button(enabled=!busy,onClick={scope.launch{busy=true;message="Fetching worker log...";try{log=onFetchLog(jobId);message="Worker log loaded.";findings=BuildDiagnostics.analyze(log)}catch(e:Exception){message=e.message?:"Log retrieval failed."}finally{busy=false}}},modifier=Modifier.fillMaxWidth()){Text(if(busy)"Fetching..." else "Fetch full Gradle log")}
  if(message.isNotBlank())Text(message,color=if(message.contains("404"))MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
  OutlinedTextField(log,{log=it},label={Text("Full Gradle output")},placeholder={Text("Paste the complete console output, including the first error...")},modifier=Modifier.fillMaxWidth().heightIn(min=130.dp),minLines=5,maxLines=12)
  Button(enabled=log.isNotBlank(),onClick={findings=BuildDiagnostics.analyze(log)},modifier=Modifier.fillMaxWidth()){Text("Diagnose offline")}
  findings.forEach{f->Card(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
   Text(f.title,style=MaterialTheme.typography.titleMedium);Text("${f.category} · confidence ${f.confidence}",style=MaterialTheme.typography.labelMedium);Text(f.explanation)
   if(f.evidence.isNotBlank()){Text("Matched evidence",style=MaterialTheme.typography.labelLarge);SelectionContainer{Text(f.evidence,fontFamily=FontFamily.Monospace,style=MaterialTheme.typography.bodySmall)}}
   f.steps.forEachIndexed{i,s->Text("${i+1}. $s",style=MaterialTheme.typography.bodySmall)}
  }}}
  HorizontalDivider()
  Text("Offline knowledge library",style=MaterialTheme.typography.titleMedium)
  Text("Bundled expert guides are copied into app-private files/knowledge storage and work without internet.",style=MaterialTheme.typography.bodySmall)
  SelectionContainer{Text(guide,style=MaterialTheme.typography.bodySmall)}
 }
}