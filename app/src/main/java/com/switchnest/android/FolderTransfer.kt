package com.switchnest.android

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract as D
import java.net.InetAddress

object FolderTransfer {
    data class Node(val entry:BrowserEntry,val parts:List<String>)
    fun plan(root:BrowserEntry,children:(BrowserEntry,List<String>)->List<BrowserEntry>,check:()->Unit):List<Node> {
        val nodes=mutableListOf<Node>()
        val seen=mutableSetOf<String>()
        fun visit(e:BrowserEntry,parts:List<String>) {
            check()
            require(parts.size<=32 && nodes.size<4096 && FtpBrowser.validName(e.name)) { "Folder exceeds safe limits or contains an invalid name" }
            require(seen.add(parts.joinToString("/").lowercase(java.util.Locale.ROOT))) { "Duplicate destination path" }
            nodes.add(Node(e,parts))
            if(e.directory) children(e,parts).forEach { visit(it,parts+it.name) }
        }
        visit(root,listOf(root.name))
        return nodes
    }
    fun totalBytes(nodes:List<Node>):Long {
        var total=0L
        for(node in nodes) if(!node.entry.directory) {
            val size=node.entry.size
            if(size<0 || size>Long.MAX_VALUE-total) return -1L
            total+=size
        }
        return total
    }
    private fun localList(resolver:ContentResolver,root:Uri,id:String):List<BrowserEntry> {
        val cols=arrayOf(D.Document.COLUMN_DOCUMENT_ID,D.Document.COLUMN_DISPLAY_NAME,D.Document.COLUMN_MIME_TYPE,D.Document.COLUMN_SIZE)
        return resolver.query(D.buildChildDocumentsUriUsingTree(root,id),cols,null,null,null)?.use { c ->
            val rows=mutableListOf<BrowserEntry>()
            while(c.moveToNext()) {
                require(rows.size<4096) { "Too many folder entries" }
                rows.add(BrowserEntry(c.getString(1).orEmpty(),c.getString(2)==D.Document.MIME_TYPE_DIR,if(c.isNull(3)) -1 else c.getLong(3),c.getString(0)))
            }
            rows
        } ?: error("Cannot list phone folder")
    }
    fun transfer(resolver:ContentResolver,root:Uri,folder:String,source:InetAddress,target:InetAddress,port:Int,path:String,entry:BrowserEntry,upload:Boolean,task:TransferMonitor,progress:(Int,Int,Long,Long)->Unit) = FtpBrowser.exclusive {
        fun remote(parts:List<String>)=parts.fold(path) { p,n -> FtpBrowser.childPath(p,n) }
        val nodes=plan(entry,{ e,parts -> if(upload) localList(resolver,root,e.id) else FtpBrowser.list(source,target,port,remote(parts)) },task::check)
        val total=totalBytes(nodes)
        task.expectedTotal.set(total)
        val localIds=mutableMapOf<List<String>,String>(emptyList<String>() to folder)
        var bytes=0L
        // Reject existing root rather than merging or overwriting.
        if(upload) check(FtpBrowser.list(source,target,port,path).none { it.name.equals(entry.name,true) }) { "Destination folder already exists" }
        else check(localList(resolver,root,folder).none { it.name.equals(entry.name,true) }) { "Destination folder already exists" }
        nodes.forEachIndexed { i,node ->
            task.check()
            progress(i,nodes.size,bytes,total)
            val e=node.entry
            val parent=node.parts.dropLast(1)
            if(upload) {
                if(e.directory) FtpBrowser.mutate(source,target,port,remote(parent),"Create folder",null,e.name)
                else {
                    val child=TransferMonitor(e.name,e.size,true,task)
                    resolver.openInputStream(D.buildDocumentUriUsingTree(root,e.id))?.use { FtpBrowser.upload(source,target,port,remote(parent),e.name,it,child) } ?: error("Cannot open phone file")
                    bytes+=child.bytes.get()
                }
            } else {
                val id=localIds[parent] ?: error("Missing destination parent")
                check(localList(resolver,root,id).none { it.name.equals(e.name,true) }) { "Destination already exists" }
                val parentUri=D.buildDocumentUriUsingTree(root,id)
                if(e.directory) {
                    val uri=D.createDocument(resolver,parentUri,D.Document.MIME_TYPE_DIR,e.name) ?: error("Cannot create folder")
                    localIds[node.parts]=D.getDocumentId(uri)
                } else {
                    val temp=D.createDocument(resolver,parentUri,"application/octet-stream","switchnest-"+java.util.UUID.randomUUID()+".part") ?: error("Cannot create temporary file")
                    val child=TransferMonitor(e.name,e.size,false,task)
                    var done=false
                    try {
                        resolver.openOutputStream(temp,"w")?.use { FtpBrowser.download(source,target,port,remote(node.parts),it,child) } ?: error("Cannot open destination")
                        child.finalizeTransfer()
                        check(localList(resolver,root,id).none { it.name.equals(e.name,true) }) { "Destination already exists" }
                        check(D.renameDocument(resolver,temp,e.name)!=null) { "Cannot finalize download" }
                        done=true
                        bytes+=child.bytes.get()
                    } finally { if(!done) runCatching { D.deleteDocument(resolver,temp) } }
                }
            }
            progress(i+1,nodes.size,bytes,total)
        }
        task.finalizeTransfer()
    }
}
