package it.edilmilan.ge360.core.common.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import android.widget.ImageView
import it.edilmilan.ge360.core.common.R
import java.lang.ref.WeakReference
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.RejectedExecutionException

/** Bounded thumbnail decoder, separate from database work. Recycled views
 * cancel queued work; running decoding is not interrupted. */
object GeThumbnails {
    private val cacheLock=Any()
    private var epoch=0L
    private var cacheEpoch=0L
    private val cache=object : LruCache<String,Bitmap>(
        (Runtime.getRuntime().maxMemory()/8/1024).coerceIn(1024,16*1024).toInt()
    ) {
        override fun sizeOf(key:String,value:Bitmap):Int =
            ((value.allocationByteCount.toLong()+1023)/1024).coerceAtLeast(1).toInt()
    }
    private val decoder=ThreadPoolExecutor(2,2,0L,TimeUnit.MILLISECONDS,ArrayBlockingQueue<Runnable>(48),
        { task -> Thread(task,"ge360-thumbnail").apply { isDaemon=true; priority=Thread.NORM_PRIORITY-1 } })
    private val tagKey=R.id.ge360_thumb_tag
    private class Ticket(val target:WeakReference<ImageView>,val context:Context,
                         val uri:String,val size:Int,val key:String) {
        @Volatile var cancelled=false
        var runnable:Runnable?=null
    }

    /** Must be called on the UI thread, like load. */
    fun cancel(target:ImageView) {
        val old=target.getTag(tagKey) as? Ticket ?: return
        old.cancelled=true
        old.runnable?.let { decoder.remove(it) }
        GeAsync.cancel(old)
        target.setTag(tagKey,null)
    }

    fun load(target:ImageView,uriText:String,sizePx:Int,placeholder:Int=Ge360Brand.ForestSoft) {
        cancel(target)
        val size=sizePx.coerceIn(1,1024)
        val ticket=Ticket(WeakReference(target),target.context.applicationContext,uriText,size,"$uriText@$size")
        target.setTag(tagKey,ticket)
        val cached=synchronized(cacheLock) { cache.get(ticket.key) }
        if(cached!=null) { target.setImageBitmap(cached); return }
        target.setImageBitmap(null)
        target.setBackgroundColor(placeholder)
        enqueue(ticket)
    }

    private fun enqueue(ticket:Ticket) {
        val target=ticket.target.get() ?: return
        if(ticket.cancelled || target.getTag(tagKey)!==ticket) return
        val (version,cacheVersion)=synchronized(cacheLock) { epoch to cacheEpoch }
        val work=Runnable {
            if(!ticket.cancelled && ticket.target.get()!=null) {
                val bitmap=synchronized(cacheLock) { cache.get(ticket.key) }
                    ?: decode(ticket.context,ticket.uri,ticket.size)
                synchronized(cacheLock) {
                    if(bitmap!=null && version==epoch && cacheVersion==cacheEpoch && !ticket.cancelled) cache.put(ticket.key,bitmap)
                }
                GeAsync.onMain {
                    val current=ticket.target.get()
                    if(current!=null && !ticket.cancelled && current.getTag(tagKey)===ticket) {
                        if(synchronized(cacheLock) { epoch==version }) {
                            if(bitmap!=null) current.setImageBitmap(bitmap)
                        } else enqueue(ticket)
                    }
                }
            }
        }
        ticket.runnable=work
        try { decoder.execute(work) }
        catch(_:RejectedExecutionException) {
            // No silent loss of the latest visible request when the bounded
            // queue is full. One retry per target; rebinding cancels it.
            GeAsync.onMainDelayed(120,ticket) { enqueue(ticket) }
        }
    }

    fun clear() { synchronized(cacheLock) { epoch++; cache.evictAll() } }
    /** Memory pressure alone must not trigger re-decoding pending images.
     * Already visible bitmaps are owned by their ImageViews, not the cache. */
    fun trimMemory(aggressive:Boolean=false) { synchronized(cacheLock) {
        cacheEpoch++
        if(aggressive) cache.evictAll() else cache.trimToSize(cache.maxSize()/2)
    } }
    fun invalidate(uriText:String) { synchronized(cacheLock) {
        epoch++
        cache.snapshot().keys.filter { it.substringBeforeLast('@')==uriText }.forEach { cache.remove(it) }
    } }

    private fun decode(context:Context,uriText:String,sizePx:Int):Bitmap?=runCatching {
        val uri=Uri.parse(uriText)
        val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it,null,bounds) }
        if(bounds.outWidth<=0 || bounds.outHeight<=0) return@runCatching null
        val options=BitmapFactory.Options().apply {
            inSampleSize=sampleSize(bounds.outWidth,bounds.outHeight,sizePx)
            inPreferredConfig=Bitmap.Config.RGB_565
        }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it,null,options) }
    }.getOrNull()

    internal fun sampleSize(width:Int,height:Int,targetPx:Int):Int=ThumbnailBudget.sampleSize(width,height,targetPx)
}
