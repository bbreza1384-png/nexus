package app.nexusvpn.core.engine

import app.nexusvpn.core.config.AppSettings
import app.nexusvpn.core.config.SplitMode
import app.nexusvpn.core.diagnostics.FailureKind
import app.nexusvpn.core.session.EngineBusyException
import app.nexusvpn.core.session.EngineStartAbortedException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private object NoHost : EngineHost {
    override fun openTun(spec: TunSpec): Int = 1
    override fun onReloadRequested() {}
    override fun onEngineStopped() {}
    override fun onNetworkChanged() {}
}

private class FakeFactory(
    type: EngineType = EngineType.SING_BOX,
    capabilities: EngineCapabilities = SingBoxCapabilities.value,
    private val log: MutableList<String> = mutableListOf(),
) : VpnEngineFactory<EngineHost> {
    override val descriptor = EngineDescriptor(type, capabilities)
    var available: EngineAvailability = EngineAvailability.Available
    var failInitialize = false
    var failValidate = false
    var failStart = false
    var gate: CountDownLatch? = null
    val entered = CountDownLatch(1)

    override fun availability() = available
    override fun initialize() = check(!failInitialize) { "no native library" }
    override fun validate(configuration: EngineConfiguration) = check(!failValidate) { "decode config" }

    override fun create(host: EngineHost): VpnEngine {
        val name = descriptor.type.id
        log += "create:$name"
        return object : VpnEngine {
            override fun start(configuration: EngineConfiguration, prepared: () -> Unit) {
                entered.countDown()
                gate?.await(5, TimeUnit.SECONDS)
                check(!failStart) { "engine refused" }
                prepared()
                log += "start:$name"
            }

            override fun close() {
                log += "close:$name"
            }
        }
    }
}

class EngineTest {
    private val vless = EngineRequirements.forProfile("vless", AppSettings())
    private val log = mutableListOf<String>()
    private val singBox = FakeFactory(log = log)
    private val xray = FakeFactory(EngineType.XRAY, log = log)

    private fun registry(vararg factories: FakeFactory) =
        EngineRegistry<EngineHost>().also { r -> factories.forEach { r.register(it) } }

    private fun manager(vararg factories: FakeFactory): EngineManager<EngineHost> {
        val registry = registry(*factories)
        return EngineManager(registry, EngineSelector(registry), busyWaitMs = 200)
    }

    private fun EngineManager<EngineHost>.connect(preference: EnginePreference = EnginePreference()) {
        val ticket = ticket()
        val plan = prepare(vless, preference) { EngineConfiguration(it, vless.format, "{}") }
        start(plan, ticket, { NoHost }) {}
    }

    private fun rejected(selection: EngineSelection) = (selection as EngineSelection.Rejected).error

    @Test fun registryRejectsDuplicatesAndKeepsOrder() {
        val registry = registry(singBox, xray)
        assertEquals(listOf(EngineType.SING_BOX, EngineType.XRAY), registry.types())
        assertFailsWith<IllegalArgumentException> { registry.register(FakeFactory()) }
    }

    @Test fun missingAndUnavailableEnginesDoNotResolve() {
        val registry = registry(singBox)
        assertFailsWith<EngineError.NotRegistered> { registry.resolve(EngineType.XRAY) }
        singBox.available = EngineAvailability.Unavailable("wrong ABI")
        assertFailsWith<EngineError.Unavailable> { registry.resolve(EngineType.SING_BOX) }
    }

    @Test fun automaticSelectionPrefersTheDefault() {
        val selector = EngineSelector(registry(xray, singBox))
        assertEquals(EngineSelection.Selected(EngineType.SING_BOX), selector.select(vless))
    }

    @Test fun automaticSelectionUsesTheOnlyCompatibleEngine() {
        singBox.available = EngineAvailability.Unavailable("broken")
        val selector = EngineSelector(registry(singBox, xray))
        assertEquals(EngineSelection.Selected(EngineType.XRAY), selector.select(vless))
    }

    @Test fun automaticSelectionFailsWhenNothingIsCompatible() {
        singBox.available = EngineAvailability.Unavailable("broken")
        assertTrue(rejected(EngineSelector(registry(singBox)).select(vless)) is EngineError.NoCompatibleEngine)
    }

    @Test fun anExplicitChoiceIsNeverReplaced() {
        val selector = EngineSelector(registry(singBox))
        val error = rejected(selector.select(vless, EnginePreference(user = EngineType.XRAY)))
        assertTrue(error is EngineError.NotRegistered)
    }

    @Test fun theProfileChoiceWinsOverTheUserChoice() {
        val selector = EngineSelector(registry(singBox, xray))
        val preference = EnginePreference(profile = EngineType.XRAY, user = EngineType.SING_BOX)
        assertEquals(EngineSelection.Selected(EngineType.XRAY), selector.select(vless, preference))
    }

    @Test fun missingCapabilitiesAreRejected() {
        val weak = FakeFactory(EngineType.XRAY, SingBoxCapabilities.value.copy(features = setOf(EngineFeature.TUN)))
        val error = rejected(EngineSelector(registry(weak)).select(vless, EnginePreference(user = EngineType.XRAY)))
        assertTrue(error is EngineError.Unsupported)
        assertEquals(FailureKind.CONFIG, FailureKind.of(error))
    }

    @Test fun requirementsFollowTheSettings() {
        val settings = AppSettings(splitMode = SplitMode.EXCLUDE, splitPackages = setOf("a.b"), blockDomains = "x.com")
        val generated = EngineRequirements.forProfile("vless", settings)
        assertTrue(EngineFeature.SPLIT_TUNNEL in generated.features)
        assertTrue(EngineFeature.DOMAIN_RULES in generated.features)
        assertEquals(setOf(EngineFeature.TUN), EngineRequirements.forProfile("json", settings).features)
    }

    @Test fun switchingClosesTheOldEngineBeforeCreatingTheNew() {
        val engines = manager(singBox, xray)
        engines.connect()
        engines.connect(EnginePreference(user = EngineType.XRAY))
        assertEquals(
            listOf("create:sing-box", "start:sing-box", "close:sing-box", "create:xray", "start:xray"),
            log,
        )
        assertEquals(1, engines.liveEngines)
        assertEquals(EngineStatus(EnginePhase.RUNNING, EngineType.XRAY), engines.status.value)
    }

    @Test fun aRejectedTargetLeavesTheRunningEngineAlone() {
        val engines = manager(singBox, xray)
        engines.connect()
        xray.failValidate = true
        assertFailsWith<IllegalStateException> { engines.connect(EnginePreference(user = EngineType.XRAY)) }
        xray.failValidate = false
        xray.failInitialize = true
        assertFailsWith<EngineError.InitializationFailed> { engines.connect(EnginePreference(user = EngineType.XRAY)) }
        assertEquals(listOf("create:sing-box", "start:sing-box"), log)
        assertEquals(EnginePhase.RUNNING, engines.status.value.phase)
    }

    @Test fun aFailedStartIsClosedByStop() {
        singBox.failStart = true
        val engines = manager(singBox)
        assertFailsWith<IllegalStateException> { engines.connect() }
        assertEquals(EnginePhase.FAILED, engines.status.value.phase)
        engines.stop()
        assertEquals(0, engines.liveEngines)
        assertEquals(listOf("create:sing-box", "close:sing-box"), log)
    }

    @Test fun aStopWhilePreparingCancelsTheStart() {
        val engines = manager(singBox)
        val ticket = engines.ticket()
        val plan = engines.prepare(vless) { EngineConfiguration(it, vless.format, "{}") }
        engines.stop()
        assertFailsWith<EngineStartAbortedException> { engines.start(plan, ticket, { NoHost }) {} }
        assertEquals(0, engines.liveEngines)
        assertEquals(EnginePhase.STOPPED, engines.status.value.phase)
    }

    @Test fun aStopDuringStartClosesTheEngineOnce() {
        val gate = CountDownLatch(1)
        singBox.gate = gate
        val engines = manager(singBox)
        val starter = thread { engines.connect() }
        assertTrue(singBox.entered.await(5, TimeUnit.SECONDS))
        engines.stop()
        gate.countDown()
        starter.join(5_000)
        assertFalse(starter.isAlive)
        assertEquals(1, log.count { it == "close:sing-box" })
        assertEquals(0, engines.liveEngines)
        assertEquals(EnginePhase.STOPPED, engines.status.value.phase)
    }

    @Test fun aSecondStartCannotCreateASecondEngine() {
        val gate = CountDownLatch(1)
        singBox.gate = gate
        val engines = manager(singBox)
        val first = thread { engines.connect() }
        assertTrue(singBox.entered.await(5, TimeUnit.SECONDS))
        assertFailsWith<EngineBusyException> { engines.connect() }
        gate.countDown()
        first.join(5_000)
        assertFalse(first.isAlive)
        assertEquals(1, log.count { it == "create:sing-box" })
        assertEquals(0, engines.liveEngines)
    }

    @Test fun configurationsAreNeverPrinted() {
        val text = EngineConfiguration(EngineType.SING_BOX, ConfigFormat.SING_BOX_JSON, "secret").toString()
        assertFalse("secret" in text)
        assertNull(EngineType.fromId("nothing"))
    }

    @Test fun routesDefaultPerAddressFamily() {
        val spec = TunSpec(mtu = 1500, autoRoute = true, addresses4 = listOf(IpRange("172.19.0.1", 30)))
        assertEquals(listOf(IpRange("0.0.0.0", 0)), spec.effectiveRoutes)
        val explicit = spec.copy(routes4 = listOf(IpRange("10.0.0.0", 8)), addresses6 = listOf(IpRange("fd::1", 126)))
        assertEquals(listOf(IpRange("10.0.0.0", 8), IpRange("::", 0)), explicit.effectiveRoutes)
    }
}
