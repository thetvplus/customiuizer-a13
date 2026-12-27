package tv.withaibuild.customiuizer.mods.utils

import java.lang.reflect.Method

/**
 * Thread-local recorder that turns legacy hook calls inside a canary installer
 * into a typed [HookInstallResult].
 *
 * - [withSession] is called by [tv.withaibuild.customiuizer.mods.catalog.FeatureCatalog]
 *   around the legacy installer.
 * - [ModuleHelper] wrappers call the `record*` methods only when [isRecording]
 *   is true, so non-catalog calls pay only a boolean check.
 * - The session is removed in `finally` so ThreadLocal is always cleared,
 *   even when the installer throws.
 *
 * The resolver and its loader are scoped to the session. No live callback,
 * host object or exception is retained in the diagnostic result.
 */
object HookInstaller {

    private class Session(
        val resolver: HookTargetResolver,
        val contract: HookTargetContract,
        val selectedVariant: FeatureTargetVariant,
        val diagnosticId: String,
        val classLoader: ClassLoader
    ) {
        val recordsById = LinkedHashMap<String, HookTargetRecord>()

        init {
            for (requirement in selectedVariant.requirements) {
                when (requirement) {
                    is SingleTargetRequirement -> add(requirement.target, requirement.id)
                    is AnyOfRequirement -> for (target in requirement.candidates) add(target, requirement.id)
                }
            }
        }

        private fun add(target: HookTargetSpec, requirementId: String) {
            recordsById[target.id] = HookTargetRecord(target, requirementId)
        }
    }

    private val session = ThreadLocal<Session?>()

    @JvmStatic
    fun isRecording(): Boolean = session.get() != null

    /**
     * Run a legacy installer inside a scoped install session.
     *
     * - Nested sessions are rejected with [IllegalStateException].
     * - The session is bound to the current thread and the supplied ClassLoader.
     * - The session is removed in `finally`, even on exception.
     * - The result is produced by [HookEvidenceEvaluator] and is an immutable
     *   value object.
     */
    @JvmStatic
    fun withSession(
        resolver: HookTargetResolver,
        contract: HookTargetContract,
        diagnosticId: String,
        classLoader: ClassLoader,
        compatibilityResult: HookInstallResult? = null,
        block: () -> Unit
    ): HookInstallResult {
        if (session.get() != null) {
            throw IllegalStateException("HookInstaller session already active on this thread")
        }
        val selected = if (compatibilityResult != null) {
            val sv = compatibilityResult.selectedVariant
                ?: throw IllegalStateException("Contract ${contract.featureId} requires selected variant")
            val contractVariant = contract.variants.find { it.id == sv.id }
                ?: throw IllegalArgumentException(
                    "Selected variant ${sv.id} does not belong to contract ${contract.featureId}"
                )
            if (sv != contractVariant) {
                throw IllegalArgumentException(
                    "Selected variant ${sv.id} targets do not match contract ${contract.featureId}"
                )
            }
            contractVariant
        } else if (contract.variants.size == 1) {
            contract.variants[0]
        } else {
            throw IllegalStateException(
                "Contract ${contract.featureId} requires selected variant"
            )
        }
        val s = Session(resolver, contract, selected, diagnosticId, classLoader)
        session.set(s)
        try {
            if (compatibilityResult != null) {
                populateFromCompatibility(compatibilityResult)
            }
            block()
            return finalize(s)
        } finally {
            session.remove()
        }
    }

    private fun finalize(s: Session): HookInstallResult = HookEvidenceEvaluator.evaluate(
        s.selectedVariant, s.recordsById.values.toList(), HookEvidenceEvaluator.EvidencePhase.INSTALLATION
    )

    private fun populateFromCompatibility(result: HookInstallResult) {
        val s = session.get() ?: return
        for (record in result.records) {
            val sessionRecord = s.recordsById[record.spec.id] ?: continue
            require(record.spec == sessionRecord.spec) { "Mismatched target ${record.spec.id}" }
            val isPassive = record.spec.operation == HookOperation.CLASS_RESOLUTION ||
                    record.spec.operation == HookOperation.FIELD_RESOLUTION
            s.recordsById[record.spec.id] = sessionRecord.copy(
                resolved = record.resolved,
                installed = if (isPassive) record.resolved else sessionRecord.installed,
                failureReason = record.failureReason,
                failureType = record.failureType
            )
        }
    }

    /**
     * Resolve a class from the session resolver, or fall back to plain
     * ClassLoader resolution. Used by [ModuleHelper] wrappers to avoid a second
     * Class.forName call when a class was already resolved during compatibility.
     */
    @JvmStatic
    fun resolveClassIfRecording(className: String, classLoader: ClassLoader): Class<*>? {
        val s = session.get() ?: return null
        require(classLoader === s.classLoader) {
            "Installer ClassLoader differs from resolver ClassLoader for ${s.contract.featureId}"
        }
        return s.resolver.resolveClass(className, s.diagnosticId)
    }

    /**
     * Resolve a method from the session resolver. Returns null if no session is
     * active so the caller can fall back to the legacy path.
     */
    @JvmStatic
    fun resolveMethodIfRecording(className: String, methodName: String, parameterTypes: Array<Class<*>>): Method? {
        val s = session.get() ?: return null
        return s.resolver.resolveMethod(className, methodName, *parameterTypes, diagnosticId = s.diagnosticId)
    }

    /**
     * Mark a contract candidate as installed.
     *
     * [count] is used by [ModuleHelper.hookAllMethods] /
     * [ModuleHelper.hookAllConstructors] to record how many overloads/constructors
     * were actually hooked.
     *
     * The [operation] and [parameterTypes] are matched against the contract
     * candidate so exact-method and all-method targets do not impersonate each
     * other, and same-name overloads do not collide.
     */
    @JvmStatic
    fun recordInstall(
        className: String,
        memberName: String?,
        operation: HookOperation,
        parameterTypes: List<Class<*>>,
        count: Int = 1
    ) {
        val s = session.get() ?: return
        if (count <= 0) return
        for (record in matchingRecords(s, className, memberName, operation, parameterTypes)) {
            val spec = record.spec
            s.recordsById[spec.id] = record.copy(
                installed = true,
                failureReason = null,
                failureType = null,
                installedCount = maxOf(count, record.installedCount)
            )
        }
    }

    /** Mark a target as failed, but only if it is not already installed. */
    @JvmStatic
    fun recordFailure(
        className: String,
        memberName: String?,
        operation: HookOperation,
        parameterTypes: List<Class<*>>,
        reason: HookFailureReason
    ) = recordFailure(className, memberName, operation, parameterTypes, reason, null)

    @JvmStatic
    fun recordFailure(
        className: String,
        memberName: String?,
        operation: HookOperation,
        parameterTypes: List<Class<*>>,
        reason: HookFailureReason,
        failureType: String?
    ) {
        val s = session.get() ?: return
        for (record in matchingRecords(s, className, memberName, operation, parameterTypes)) {
            if (!record.installed && record.failureReason == null) {
                s.recordsById[record.spec.id] = record.copy(
                    failureReason = reason,
                    failureType = failureType
                )
            }
        }
    }

    /**
     * Mark every target that uses [className] as failed because the class itself
     * could not be found.
     */
    @JvmStatic
    fun recordClassFailure(className: String, reason: HookFailureReason) {
        val s = session.get() ?: return
        for (record in s.recordsById.values) {
            if (record.spec.className == className && !record.installed && record.failureReason == null) {
                s.recordsById[record.spec.id] = record.copy(failureReason = reason)
            }
        }
    }

    private fun matchingRecords(
        s: Session,
        className: String,
        memberName: String?,
        operation: HookOperation,
        parameterTypes: List<Class<*>>
    ): List<HookTargetRecord> {
        val result = ArrayList<HookTargetRecord>()
        for (record in s.recordsById.values) {
            if (record.spec.className == className &&
                record.spec.operation == operation &&
                (memberName == null || record.spec.memberName == memberName) &&
                parameterTypesMatch(record.spec, operation, parameterTypes)
            ) {
                result.add(record)
            }
        }
        return result
    }

    private fun parameterTypesMatch(
        spec: HookTargetSpec,
        operation: HookOperation,
        parameterTypes: List<Class<*>>
    ): Boolean {
        return when (operation) {
            HookOperation.ALL_METHODS_BY_NAME,
            HookOperation.ALL_CONSTRUCTORS,
            HookOperation.CLASS_RESOLUTION,
            HookOperation.FIELD_RESOLUTION -> true
            else -> spec.parameterTypes == parameterTypes
        }
    }
}
