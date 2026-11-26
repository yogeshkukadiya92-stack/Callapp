package com.callflow.app.telecom

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.telecom.TelecomManager
import androidx.test.core.app.ApplicationProvider
import com.callflow.app.core.contacts.DeviceContactResolver
import com.callflow.app.core.model.Outcome
import com.callflow.app.core.phone.CountryAwarePhoneNumberNormalizer
import com.callflow.app.data.local.CallFlowDao
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CallIntegrationManagerTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val telecom get() = shadowOf(context.getSystemService(TelecomManager::class.java))
    private lateinit var integration: SafeDialerCallIntegrationManager

    @Before fun setup() {
        ActiveCallTracker.clear()
        // Identity enrichment is independent of starting the phone call.
        val dao = Proxy.newProxyInstance(CallFlowDao::class.java.classLoader, arrayOf(CallFlowDao::class.java)) { _, _, _ ->
            throw UnsupportedOperationException("Identity lookup unavailable")
        } as CallFlowDao
        integration = SafeDialerCallIntegrationManager(context,
            CallerIdentityResolver(dao, CountryAwarePhoneNumberNormalizer(), DeviceContactResolver(context)),
            CallNotificationManager(context))
    }

    @Test fun directCallUsesTelecomWithCleanNumber() {
        shadowOf(context).grantPermissions(Manifest.permission.CALL_PHONE)
        telecom.setCallPhonePermission(true)
        assertTrue(integration.initiateCall("+91 98765-43210") is Outcome.Success)
        assertEquals("tel", telecom.onlyOutgoingCall.address.scheme)
        assertEquals("+919876543210", telecom.onlyOutgoingCall.address.schemeSpecificPart)
        assertNull(shadowOf(context).nextStartedActivity)
    }

    @Test fun missingPermissionOpensDialerWithoutClaimingActiveCall() {
        shadowOf(context).denyPermissions(Manifest.permission.CALL_PHONE)
        assertTrue(integration.initiateCall("+919876543210") is Outcome.Success)
        assertEquals(Intent.ACTION_DIAL, shadowOf(context).nextStartedActivity.action)
        assertTrue(telecom.allOutgoingCalls.isEmpty())
        assertNull(ActiveCallTracker.getLastOutgoingNumberIfRecent())
    }

    @Test fun unavailableSelectedSimDoesNotSilentlyCallOnAnotherSim() {
        shadowOf(context).grantPermissions(Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE)
        telecom.setReadPhoneStatePermission(true)
        telecom.setCallPhonePermission(true)
        assertTrue(integration.initiateCall("+919876543210", "removed-sim") is Outcome.Failure)
        assertTrue(telecom.allOutgoingCalls.isEmpty())
        assertNull(ActiveCallTracker.getLastOutgoingNumberIfRecent())
    }
}
