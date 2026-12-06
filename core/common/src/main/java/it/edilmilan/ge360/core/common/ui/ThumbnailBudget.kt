package it.edilmilan.ge360.core.common.ui

/** Bound decoded pixel count and the longest side even for panoramic photos.
 * The decoder may still need temporary native memory; this is not an absolute
 * process-memory guarantee. */
internal object ThumbnailBudget {
    fun sampleSize(width: Int,height: Int,targetPx: Int): Int {
        require(width>0 && height>0)
        val target=targetPx.coerceIn(1,1024).toLong()
        var sample=1
        fun ceilDimension(value: Int)= (value.toLong()+sample-1)/sample
        while(minOf(width,height).toLong()/sample/2>=target ||
            maxOf(ceilDimension(width),ceilDimension(height))>2048 ||
            ceilDimension(width)*ceilDimension(height)>2_000_000L) sample*=2
        return sample
    }
}
