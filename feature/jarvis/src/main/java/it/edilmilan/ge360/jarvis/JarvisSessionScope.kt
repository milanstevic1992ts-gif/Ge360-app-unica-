package it.edilmilan.ge360.jarvis

import android.content.Context
import it.edilmilan.ge360.core.bridge.BridgeServiceConfig
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** Shared Home/Activity request gate; history is scoped to endpoint and credential. */
object JarvisSessionScope {
    private val active=AtomicBoolean(false)
    private val epoch=java.util.concurrent.atomic.AtomicLong()
    fun revision()=epoch.get()
    fun acquire():Boolean {
        if(!active.compareAndSet(false,true)) return false
        epoch.incrementAndGet()
        return true
    }
    fun release() { active.set(false) }
    fun busy()=active.get()
    private fun prefs(c:Context)=c.applicationContext.getSharedPreferences("ge360_jarvis_ui",Context.MODE_PRIVATE)
    fun uncertain(c:Context)=prefs(c).getBoolean("execution_unconfirmed_v1",false)
    @Synchronized fun session(c:Context,config:BridgeServiceConfig):String {
        val p=prefs(c)
        val old=p.getString("session_id","").orEmpty()
        if(uncertain(c)) {
            require(JarvisReliabilityPolicy.validId(old)) { "Sessione incerta: verifica sul server" }
            return old
        }
        val binding=JarvisExecutionConsent.fingerprint(config.baseUrl+"\n"+config.token)
        if(JarvisReliabilityPolicy.validId(old) && p.getString("session_binding_v1","")==binding) return old
        return write(c,binding)
    }
    @Synchronized fun reset(c:Context,config:BridgeServiceConfig):String {
        require(!busy() && !uncertain(c))
        return write(c,JarvisExecutionConsent.fingerprint(config.baseUrl+"\n"+config.token))
    }
    private fun write(c:Context,binding:String):String {
        epoch.incrementAndGet()
        val id=UUID.randomUUID().toString()
        check(prefs(c).edit().putString("session_id",id).putString("session_binding_v1",binding).commit()) {
            "Sessione Jarvis non salvata"
        }
        return id
    }
}
