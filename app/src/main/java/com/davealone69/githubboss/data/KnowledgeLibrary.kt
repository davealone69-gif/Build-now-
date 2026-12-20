package com.davealone69.githubboss.data

import android.content.Context
import java.io.File

class KnowledgeLibrary(private val context:Context){
 fun load():String{
  val folder=File(context.filesDir,"knowledge").apply{mkdirs()}
  val text=context.assets.open("knowledge/build-guide.md").bufferedReader().use{it.readText()}
  val target=File(folder,"build-guide.md")
  if(!target.exists()||target.readText()!=text)target.writeText(text)
  return target.readText()
 }
}