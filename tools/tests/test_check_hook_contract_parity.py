#!/usr/bin/env python3
"""Unit tests for check_hook_contract_parity."""
from __future__ import annotations

import sys
import tempfile
import unittest
from collections.abc import Callable
from pathlib import Path
from unittest.mock import patch

# Make the tools directory importable.
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import check_hook_contract_parity as parity


EXAMPLE = "ExampleHooks.kt"


def check_example(contracts: str, production: str, functions: str | list[str] = "ExampleHook") -> list[str]:
    with tempfile.TemporaryDirectory() as td:
        root = Path(td)
        (root / EXAMPLE).write_text(production, encoding="utf-8")
        return parity.check_batch({"testContract": (EXAMPLE, functions)}, contracts, root)


def extract_example(source: str) -> tuple[list[parity.ProductionTarget], list[str]]:
    with tempfile.TemporaryDirectory() as td:
        root = Path(td)
        (root / EXAMPLE).write_text(source, encoding="utf-8")
        return parity.extract_production_targets(root, EXAMPLE, "ExampleHook")


class TestParseHelpers(unittest.TestCase):
    def test_first_class_literal_prefers_dotted(self) -> None:
        args = ['"com.android.server.Foo"', 'lpparam.classLoader', '"bar"']
        self.assertEqual(parity.first_class_literal(args), "com.android.server.Foo")

    def test_first_class_literal_ignores_method_name(self) -> None:
        args = ['"bar"']
        self.assertIsNone(parity.first_class_literal(args))

    def test_first_method_literal_with_string_class(self) -> None:
        args = ['"com.android.server.Foo"', 'lpparam.classLoader', '"bar"', 'callback']
        self.assertEqual(parity.first_method_literal(args, False), "bar")

    def test_first_method_literal_with_class_variable(self) -> None:
        args = ['FooVar', '"bar"', 'callback']
        self.assertEqual(parity.first_method_literal(args, True), "bar")

    def test_unescape_dollar(self) -> None:
        self.assertEqual(parity.unescape_string(r"com.android.server.Foo\$Bar"), "com.android.server.Foo$Bar")


class TestContractParsing(unittest.TestCase):
    def test_contract_with_optional_criticality(self) -> None:
        text = '''import android.content.Context
        val noDarkForce: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
            featureId = "noDarkForce",
            requirements = listOf(
                SingleTargetRequirement(
                    target = HookTargetSpec(
                        id = "UiModeManagerService.setForceDark",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.android.server.UiModeManagerService",
                        memberName = "setForceDark",
                        parameterTypes = listOf(Context::class.java)
                    ),
                    criticality = Criticality.OPTIONAL
                )
            )
        )
        }
        '''
        targets, _, errors = parity.parse_contract_targets(text, "noDarkForce")
        self.assertEqual(errors, [])
        self.assertEqual(len(targets), 1)
        key = next(iter(targets))
        self.assertEqual(key.member_name, "setForceDark")
        self.assertEqual(key.parameter_types, ("android.content.Context",))
        self.assertEqual(targets[key][1], True)

    def test_contract_default_required(self) -> None:
        text = '''
        val appLock: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
            featureId = "appLock",
            requirements = listOf(
                SingleTargetRequirement(
                    target = HookTargetSpec(
                        id = "SecurityManagerService.removeAccessControlPassLocked",
                        operation = HookOperation.ALL_METHODS_BY_NAME,
                        className = "com.miui.server.SecurityManagerService",
                        memberName = "removeAccessControlPassLocked"
                    )
                )
            )
        )
        }
        '''
        targets, _, errors = parity.parse_contract_targets(text, "appLock")
        self.assertEqual(errors, [])
        self.assertEqual(len(targets), 1)
        key = next(iter(targets))
        self.assertEqual(targets[key][1], False)


class TestProductionParsing(unittest.TestCase):
    def test_host_parameter_is_compared_by_class_not_local_variable(self) -> None:
        source = r'''
fun install(loader: ClassLoader) {
    val param = XposedHelpers.findClassIfExists("com.example.Starter\$Request", loader) ?: return
    ModuleHelper.findAndHookMethod("com.example.Starter", loader, "execute", param, callback)
}
'''
        contract = r'''
fun share(resolver: HookTargetResolver): HookTargetContract? {
    val request = resolver.resolveClass("com.example.Starter\$Request", id) ?: return null
    return HookTargetContract(featureId = "share", requirements = listOf(
        SingleTargetRequirement(target = HookTargetSpec(id = "execute", operation = HookOperation.EXACT_METHOD,
            className = "com.example.Starter", memberName = "execute", parameterTypes = listOf(request)))))
}
'''
        batch = {"share": ("Share.kt", "install")}
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            (root / "Share.kt").write_text(source, encoding="utf-8")
            self.assertEqual([], parity.check_batch(batch, contract, root))
            errors = parity.check_batch(batch, contract.replace("$Request", "$Other"), root)
            self.assertTrue(any(e.startswith("PARAMETER_TYPES_MISMATCH:") for e in errors), errors)

    def test_parses_hook_all_methods_with_class_variable(self) -> None:
        source = '''
object SystemSecurityAndSystemHooks {
    @JvmStatic
    fun NoSignatureVerifyServiceHook(lpparam: SystemServerStartingParam) {
        val SignDetails = XposedHelpers.findClassIfExists("android.content.pm.SigningDetails", lpparam.classLoader)
        ModuleHelper.hookAllMethods(SignDetails, "checkCapability", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {}
        })
    }
}
'''
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            src = root / "tv" / "withaibuild" / "customiuizer" / "mods" / "SystemSecurityAndSystemHooks.kt"
            src.parent.mkdir(parents=True, exist_ok=True)
            src.write_text(source, encoding="utf-8")
            targets, errors = parity.extract_production_targets(root, "tv/withaibuild/customiuizer/mods/SystemSecurityAndSystemHooks.kt", "NoSignatureVerifyServiceHook")
            self.assertEqual(errors, [])
            self.assertEqual(len(targets), 1)
            self.assertEqual(targets[0].key.class_name, "android.content.pm.SigningDetails")
            self.assertEqual(targets[0].key.member_name, "checkCapability")
            self.assertEqual(targets[0].key.operation, "ALL_METHODS_BY_NAME")

    def test_parses_hook_all_constructors(self) -> None:
        source = '''
object Foo {
    @JvmStatic
    fun Bar(lpparam: SystemServerStartingParam) {
        ModuleHelper.hookAllConstructors("com.android.server.wm.WindowSurfaceController", lpparam.classLoader, object : MethodHook() {})
    }
}
'''
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            src = root / "Foo.kt"
            src.write_text(source, encoding="utf-8")
            targets, errors = parity.extract_production_targets(root, "Foo.kt", "Bar")
            self.assertEqual(errors, [])
            self.assertEqual(len(targets), 1)
            self.assertEqual(targets[0].key.member_name, "<constructors>")
            self.assertEqual(targets[0].key.operation, "ALL_CONSTRUCTORS")


class TestJvmTypeNormalization(unittest.TestCase):
    """F1 — Fully qualified JVM type normalization."""

    def test_fq_top_level_class(self) -> None:
        self.assertEqual(parity.resolve_type_expr("android.content.Context", {}), "android.content.Context")

    def test_fq_java_lang_class(self) -> None:
        self.assertEqual(parity.resolve_type_expr("java.lang.String", {}), "java.lang.String")

    def test_imported_nested_class(self) -> None:
        imports = {"Settings": "android.provider.Settings"}
        self.assertEqual(parity.resolve_type_expr("Settings.System", imports), "android.provider.Settings$System")

    def test_fq_nested_class(self) -> None:
        self.assertEqual(
            parity.resolve_type_expr("android.provider.Settings.System", {}),
            "android.provider.Settings$System",
        )

    def test_explicit_dollar_nested_name(self) -> None:
        self.assertEqual(
            parity.resolve_type_expr("android.provider.Settings$System", {}),
            "android.provider.Settings$System",
        )

    def test_import_shorthand_equals_fq_form(self) -> None:
        imports = {"Settings": "android.provider.Settings"}
        shorthand = parity.resolve_type_expr("Settings.System::class.java", imports)
        fq = parity.resolve_type_expr("android.provider.Settings.System::class.java", {})
        self.assertEqual(shorthand, fq)
        self.assertEqual(shorthand, "android.provider.Settings$System")

    def test_array_of_fq_nested(self) -> None:
        imports = {"Settings": "android.provider.Settings"}
        self.assertEqual(
            parity.resolve_type_expr("Array<Settings.System>::class.java", imports),
            "android.provider.Settings$System[]",
        )

    def test_two_overloads_remain_distinct(self) -> None:
        """Two overloads of the same member with different parameter types are both matched."""
        contracts = '''
        val testContract: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
            featureId = "testContract",
            requirements = listOf(
                SingleTargetRequirement(
                    target = HookTargetSpec(
                        id = "Foo.bar",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.example.Foo",
                        memberName = "bar",
                        parameterTypes = listOf(INT)
                    )
                ),
                SingleTargetRequirement(
                    target = HookTargetSpec(
                        id = "Foo.bar",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.example.Foo",
                        memberName = "bar",
                        parameterTypes = listOf(STRING)
                    )
                )
            )
        )
        }
        '''
        production = '''
object ExampleHooks {
    @JvmStatic
    fun ExampleHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethod("com.example.Foo", lpparam.classLoader, "bar", Int::class.javaPrimitiveType, object : MethodHook() {})
        ModuleHelper.findAndHookMethod("com.example.Foo", lpparam.classLoader, "bar", String::class.java, object : MethodHook() {})
    }
}
'''
        issues = check_example(contracts, production)
        self.assertEqual(issues, [])

    def test_ambiguous_nested_class_raises(self) -> None:
        with self.assertRaises(parity.TypeResolutionError):
            parity.resolve_type_expr("Settings.System", {})


class TestDisjointDiagnostics(unittest.TestCase):
    """F2 — Disjoint diagnostics for parameter type parity."""

    def test_one_mismatch_emits_exactly_one_parameter_types_mismatch(self) -> None:
        contracts = '''
        val testContract: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
            featureId = "testContract",
            requirements = listOf(
                SingleTargetRequirement(
                    target = HookTargetSpec(
                        id = "Foo.bar",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.example.Foo",
                        memberName = "bar",
                        parameterTypes = listOf(INT)
                    )
                )
            )
        )
        }
        '''
        production = '''
object ExampleHooks {
    @JvmStatic
    fun ExampleHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethod("com.example.Foo", lpparam.classLoader, "bar", Int::class.javaPrimitiveType, String::class.java, object : MethodHook() {})
    }
}
'''
        issues = check_example(contracts, production)
        self.assertEqual([issue.partition(":")[0] for issue in issues], ["PARAMETER_TYPES_MISMATCH"], issues)

    def test_real_base_level_orphan(self) -> None:
        contracts = '''
        val testContract: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
            featureId = "testContract",
            requirements = listOf(
                SingleTargetRequirement(
                    target = HookTargetSpec(
                        id = "Foo.bar",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.example.Foo",
                        memberName = "bar",
                        parameterTypes = listOf(INT)
                    )
                )
            )
        )
        }
        '''
        production = '''
object ExampleHooks {
    @JvmStatic
    fun ExampleHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethod("com.example.Other", lpparam.classLoader, "bar", Int::class.javaPrimitiveType, object : MethodHook() {})
    }
}
'''
        issues = check_example(contracts, production)
        self.assertCountEqual(
            [issue.partition(":")[0] for issue in issues],
            ["ORPHAN_CONTRACT_TARGET", "MISSING_CONTRACT_TARGET"], issues,
        )


class TestParameterTypesParity(unittest.TestCase):
    def test_contract_parameter_types_parsed(self) -> None:
        text = '''
        val testContract: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
            featureId = "testContract",
            requirements = listOf(
                SingleTargetRequirement(
                    target = HookTargetSpec(
                        id = "Foo.bar",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.example.Foo",
                        memberName = "bar",
                        parameterTypes = listOf(INT, BOOLEAN, STRING)
                    )
                )
            )
        )
        }
        '''
        targets, _, errors = parity.parse_contract_targets(text, "testContract")
        self.assertEqual(errors, [])
        self.assertEqual(len(targets), 1)
        key = next(iter(targets))
        self.assertEqual(key.parameter_types, ("int", "boolean", "java.lang.String"))

    def test_contract_empty_list(self) -> None:
        text = '''
        val testContract: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
            featureId = "testContract",
            requirements = listOf(
                SingleTargetRequirement(
                    target = HookTargetSpec(
                        id = "Foo.bar",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.example.Foo",
                        memberName = "bar",
                        parameterTypes = emptyList()
                    )
                )
            )
        )
        }
        '''
        targets, _, errors = parity.parse_contract_targets(text, "testContract")
        self.assertEqual(errors, [])
        self.assertEqual(len(targets), 1)
        key = next(iter(targets))
        self.assertEqual(key.parameter_types, ())

    def test_contract_no_parameter_types_defaults_empty(self) -> None:
        text = '''
        val testContract: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
            featureId = "testContract",
            requirements = listOf(
                SingleTargetRequirement(
                    target = HookTargetSpec(
                        id = "Foo.bar",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.example.Foo",
                        memberName = "bar"
                    )
                )
            )
        )
        }
        '''
        targets, _, errors = parity.parse_contract_targets(text, "testContract")
        self.assertEqual(errors, [])
        self.assertEqual(len(targets), 1)
        key = next(iter(targets))
        self.assertEqual(key.parameter_types, ())

    def test_production_extracts_exact_method_types(self) -> None:
        source = '''
object ExampleHooks {
    @JvmStatic
    fun ExampleHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethod("com.example.Foo", lpparam.classLoader, "bar", Int::class.javaPrimitiveType, String::class.java, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {}
        })
    }
}
'''
        targets, errors = extract_example(source)
        self.assertEqual(errors, [])
        self.assertEqual(len(targets), 1)
        self.assertEqual(targets[0].key.parameter_types, ("int", "java.lang.String"))

    def test_production_extracts_constructor_types(self) -> None:
        source = '''import android.content.Context

object ExampleHooks {
    @JvmStatic
    fun ExampleHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookConstructor("com.example.Foo", lpparam.classLoader, Context::class.java, String::class.java, object : MethodHook() {})
    }
}
'''
        targets, errors = extract_example(source)
        self.assertEqual(errors, [])
        self.assertEqual(len(targets), 1)
        self.assertEqual(targets[0].key.parameter_types, ("android.content.Context", "java.lang.String"))
        self.assertEqual(targets[0].key.member_name, "<constructors>")

    def test_all_methods_have_empty_types(self) -> None:
        source = '''
object ExampleHooks {
    @JvmStatic
    fun ExampleHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.hookAllMethods("com.example.Foo", lpparam.classLoader, "bar", object : MethodHook() {})
    }
}
'''
        targets, errors = extract_example(source)
        self.assertEqual(errors, [])
        self.assertEqual(len(targets), 1)
        self.assertEqual(targets[0].key.parameter_types, ())

    def test_parameter_types_mismatch_detected(self) -> None:
        contracts = '''
        val testContract: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
            featureId = "testContract",
            requirements = listOf(
                SingleTargetRequirement(
                    target = HookTargetSpec(
                        id = "Foo.bar",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.example.Foo",
                        memberName = "bar",
                        parameterTypes = listOf(INT)
                    )
                )
            )
        )
        }
        '''
        production = '''
object ExampleHooks {
    @JvmStatic
    fun ExampleHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethod("com.example.Foo", lpparam.classLoader, "bar", Int::class.javaPrimitiveType, String::class.java, object : MethodHook() {})
    }
}
'''
        issues = check_example(contracts, production)
        self.assertEqual([issue.partition(":")[0] for issue in issues], ["PARAMETER_TYPES_MISMATCH"], issues)


class TestDuplicateContractTarget(unittest.TestCase):
    """F3 — Duplicate TargetKey must not be silently overwritten."""

    def test_duplicate_identical_target(self) -> None:
        text = '''
        val testContract: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
            featureId = "testContract",
            requirements = listOf(
                SingleTargetRequirement(
                    target = HookTargetSpec(
                        id = "Foo.bar",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.example.Foo",
                        memberName = "bar",
                        parameterTypes = listOf(INT)
                    )
                ),
                SingleTargetRequirement(
                    target = HookTargetSpec(
                        id = "Foo.bar",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.example.Foo",
                        memberName = "bar",
                        parameterTypes = listOf(INT)
                    )
                )
            )
        )
        }
        '''
        targets, _, errors = parity.parse_contract_targets(text, "testContract")
        self.assertEqual([e.partition(":")[0] for e in errors], ["DUPLICATE_CONTRACT_TARGET"], errors)
        self.assertEqual(len(targets), 1)

    def test_duplicate_required_optional_target(self) -> None:
        text = '''
        val testContract: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
            featureId = "testContract",
            requirements = listOf(
                SingleTargetRequirement(
                    target = HookTargetSpec(
                        id = "Foo.bar",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.example.Foo",
                        memberName = "bar",
                        parameterTypes = listOf(INT)
                    )
                ),
                SingleTargetRequirement(
                    target = HookTargetSpec(
                        id = "Foo.bar",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.example.Foo",
                        memberName = "bar",
                        parameterTypes = listOf(INT)
                    ),
                    criticality = Criticality.OPTIONAL
                )
            )
        )
        }
        '''
        targets, _, errors = parity.parse_contract_targets(text, "testContract")
        self.assertEqual([e.partition(":")[0] for e in errors], ["DUPLICATE_CONTRACT_TARGET"], errors)
        self.assertEqual(len(targets), 1)


class TestUnresolvedParameterTypes(unittest.TestCase):
    """F4 — Unsupported parameterTypes expressions must not silently degrade to empty."""

    def test_unsupported_list_expression_fails(self) -> None:
        text = '''
        val testContract: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
            featureId = "testContract",
            requirements = listOf(
                SingleTargetRequirement(
                    target = HookTargetSpec(
                        id = "Foo.bar",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.example.Foo",
                        memberName = "bar",
                        parameterTypes = buildList { add(INT) }
                    )
                )
            )
        )
        }
        '''
        targets, _, errors = parity.parse_contract_targets(text, "testContract")
        self.assertTrue(any("UNRESOLVED_PARAMETER_TYPES" in e for e in errors), errors)
        self.assertEqual(len(targets), 0)

    def test_unresolved_type_in_list_fails(self) -> None:
        text = '''
        val testContract: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
            featureId = "testContract",
            requirements = listOf(
                SingleTargetRequirement(
                    target = HookTargetSpec(
                        id = "Foo.bar",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.example.Foo",
                        memberName = "bar",
                        parameterTypes = listOf(UNKNOWN_TYPE)
                    )
                )
            )
        )
        }
        '''
        targets, _, errors = parity.parse_contract_targets(text, "testContract")
        self.assertTrue(any("UNRESOLVED_PARAMETER_TYPES" in e for e in errors), errors)

    def test_empty_list_valid(self) -> None:
        text = '''
        val testContract: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
            featureId = "testContract",
            requirements = listOf(
                SingleTargetRequirement(
                    target = HookTargetSpec(
                        id = "Foo.bar",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.example.Foo",
                        memberName = "bar",
                        parameterTypes = emptyList()
                    )
                )
            )
        )
        }
        '''
        targets, _, errors = parity.parse_contract_targets(text, "testContract")
        self.assertEqual(errors, [])
        self.assertEqual(len(targets), 1)
        self.assertEqual(next(iter(targets)).parameter_types, ())

    def test_empty_list_of_valid(self) -> None:
        text = '''
        val testContract: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
            featureId = "testContract",
            requirements = listOf(
                SingleTargetRequirement(
                    target = HookTargetSpec(
                        id = "Foo.bar",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.example.Foo",
                        memberName = "bar",
                        parameterTypes = listOf()
                    )
                )
            )
        )
        }
        '''
        targets, _, errors = parity.parse_contract_targets(text, "testContract")
        self.assertEqual(errors, [])
        self.assertEqual(len(targets), 1)
        self.assertEqual(next(iter(targets)).parameter_types, ())


class TestAnyOfRequirement(unittest.TestCase):
    """AnyOfRequirement group semantics — candidates are not flattened."""

    def _anyof_contract(self, optional: bool = False, fallback_type: str = "String") -> str:
        crit = "Criticality.OPTIONAL" if optional else "Criticality.REQUIRED"
        primary_param = "parameterTypes = listOf(INT)"
        fallback_param = f"parameterTypes = listOf({fallback_type})"
        return f'''
        val testContract: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) {{ HookTargetContract(
            featureId = "testContract",
            requirements = listOf(
                AnyOfRequirement(
                    id = "testContract.group",
                    criticality = {crit},
                    candidates = listOf(
                        HookTargetSpec(
                            id = "Foo.bar.primary",
                            operation = HookOperation.EXACT_METHOD,
                            className = "com.example.Foo",
                            memberName = "bar",
                            {primary_param}
                        ),
                        HookTargetSpec(
                            id = "Foo.bar.fallback",
                            operation = HookOperation.EXACT_METHOD,
                            className = "com.example.Foo",
                            memberName = "bar",
                            {fallback_param}
                        )
                    )
                )
            )
        )
        }}
        '''

    def test_anyof_not_flattened_to_single_targets(self) -> None:
        contracts = self._anyof_contract()
        single, anyof, errors = parity.parse_contract_targets(contracts, "testContract")
        self.assertEqual(errors, [])
        self.assertEqual(len(single), 0)
        self.assertEqual(len(anyof), 1)
        self.assertEqual(len(anyof[0].candidates), 2)

    def test_anyof_satisfied_by_primary_candidate(self) -> None:
        contracts = self._anyof_contract()
        production = '''
object ExampleHooks {
    @JvmStatic
    fun ExampleHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethod("com.example.Foo", lpparam.classLoader, "bar", Int::class.javaPrimitiveType, object : MethodHook() {})
    }
}
'''
        issues = check_example(contracts, production)
        self.assertEqual(issues, [])

    def test_anyof_satisfied_by_fallback_candidate(self) -> None:
        contracts = self._anyof_contract()
        production = '''
object ExampleHooks {
    @JvmStatic
    fun ExampleHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethod("com.example.Foo", lpparam.classLoader, "bar", String::class.java, object : MethodHook() {})
    }
}
'''
        issues = check_example(contracts, production)
        self.assertEqual(issues, [])

    def test_anyof_unsatisfied_when_no_candidate_matches(self) -> None:
        contracts = self._anyof_contract()
        production = '''
object ExampleHooks {
    @JvmStatic
    fun ExampleHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethod("com.example.Other", lpparam.classLoader, "bar", Int::class.javaPrimitiveType, object : MethodHook() {})
    }
}
'''
        issues = check_example(contracts, production)
        self.assertCountEqual(
            [issue.partition(":")[0] for issue in issues],
            ["ANYOF_GROUP_UNSATISFIED", "MISSING_CONTRACT_TARGET"], issues,
        )

    def test_anyof_candidate_parameter_types_mismatch(self) -> None:
        contracts = '''
        val testContract: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
            featureId = "testContract",
            requirements = listOf(
                AnyOfRequirement(
                    id = "testContract.group",
                    criticality = Criticality.REQUIRED,
                    candidates = listOf(
                        HookTargetSpec(
                            id = "Foo.bar",
                            operation = HookOperation.EXACT_METHOD,
                            className = "com.example.Foo",
                            memberName = "bar",
                            parameterTypes = listOf(INT)
                        )
                    )
                )
            )
        )
        }
        '''
        production = '''
object ExampleHooks {
    @JvmStatic
    fun ExampleHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethod("com.example.Foo", lpparam.classLoader, "bar", String::class.java, object : MethodHook() {})
    }
}
'''
        issues = check_example(contracts, production)
        self.assertEqual([issue.partition(":")[0] for issue in issues], ["ANYOF_CANDIDATE_MISMATCH"], issues)

    def test_anyof_misses_production_target(self) -> None:
        contracts = self._anyof_contract()
        production = '''
object ExampleHooks {
    @JvmStatic
    fun ExampleHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethod("com.example.Missing", lpparam.classLoader, "missing", Int::class.javaPrimitiveType, object : MethodHook() {})
    }
}
'''
        issues = check_example(contracts, production)
        self.assertCountEqual(
            [issue.partition(":")[0] for issue in issues],
            ["ANYOF_GROUP_UNSATISFIED", "MISSING_CONTRACT_TARGET"], issues,
        )

    def test_anyof_criticality_required_preserved(self) -> None:
        contracts = self._anyof_contract(optional=False)
        production = '''
object ExampleHooks {
    @JvmStatic
    fun ExampleHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethodSilently("com.example.Foo", lpparam.classLoader, "bar", Int::class.javaPrimitiveType, object : MethodHook() {})
    }
}
'''
        issues = check_example(contracts, production)
        self.assertEqual([issue.partition(":")[0] for issue in issues], ["CRITICALITY_MISMATCH"], issues)

    def test_anyof_criticality_optional_preserved(self) -> None:
        contracts = self._anyof_contract(optional=True)
        production = '''
object ExampleHooks {
    @JvmStatic
    fun ExampleHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethod("com.example.Foo", lpparam.classLoader, "bar", Int::class.javaPrimitiveType, object : MethodHook() {})
    }
}
'''
        issues = check_example(contracts, production)
        self.assertEqual([issue.partition(":")[0] for issue in issues], ["CRITICALITY_MISMATCH"], issues)

    def test_anyof_with_single_target_together(self) -> None:
        contracts = '''
        val testContract: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
            featureId = "testContract",
            requirements = listOf(
                SingleTargetRequirement(
                    target = HookTargetSpec(
                        id = "Single.baz",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.example.Single",
                        memberName = "baz",
                        parameterTypes = listOf(INT)
                    )
                ),
                AnyOfRequirement(
                    id = "testContract.group",
                    criticality = Criticality.REQUIRED,
                    candidates = listOf(
                        HookTargetSpec(
                            id = "Foo.bar.primary",
                            operation = HookOperation.EXACT_METHOD,
                            className = "com.example.Foo",
                            memberName = "bar",
                            parameterTypes = listOf(INT)
                        ),
                        HookTargetSpec(
                            id = "Foo.bar.fallback",
                            operation = HookOperation.EXACT_METHOD,
                            className = "com.example.Foo",
                            memberName = "bar",
                            parameterTypes = listOf(String)
                        )
                    )
                )
            )
        )
        }
        '''
        production = '''
object ExampleHooks {
    @JvmStatic
    fun ExampleHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethod("com.example.Single", lpparam.classLoader, "baz", Int::class.javaPrimitiveType, object : MethodHook() {})
        ModuleHelper.findAndHookMethod("com.example.Foo", lpparam.classLoader, "bar", String::class.java, object : MethodHook() {})
    }
}
'''
        issues = check_example(contracts, production)
        self.assertEqual(issues, [])

    def test_empty_anyof_group(self) -> None:
        contracts = '''
        val testContract: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
            featureId = "testContract",
            requirements = listOf(
                AnyOfRequirement(
                    id = "testContract.empty",
                    criticality = Criticality.REQUIRED,
                    candidates = listOf()
                )
            )
        )
        }
        '''
        single, anyof, errors = parity.parse_contract_targets(contracts, "testContract")
        self.assertEqual(len(anyof), 0)
        self.assertTrue(any("EMPTY_ANYOF_GROUP" in e for e in errors), errors)

    def test_duplicate_anyof_candidate(self) -> None:
        contracts = '''
        val testContract: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
            featureId = "testContract",
            requirements = listOf(
                AnyOfRequirement(
                    id = "testContract.group",
                    criticality = Criticality.REQUIRED,
                    candidates = listOf(
                        HookTargetSpec(
                            id = "Foo.bar.primary",
                            operation = HookOperation.EXACT_METHOD,
                            className = "com.example.Foo",
                            memberName = "bar",
                            parameterTypes = listOf(INT)
                        ),
                        HookTargetSpec(
                            id = "Foo.bar.primary",
                            operation = HookOperation.EXACT_METHOD,
                            className = "com.example.Foo",
                            memberName = "bar",
                            parameterTypes = listOf(INT)
                        )
                    )
                )
            )
        )
        }
        '''
        single, anyof, errors = parity.parse_contract_targets(contracts, "testContract")
        self.assertEqual(len(anyof), 1)
        self.assertTrue(any("DUPLICATE_ANYOF_CANDIDATE" in e for e in errors), errors)

    def test_unparseable_anyof_candidate(self) -> None:
        contracts = '''
        val testContract: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
            featureId = "testContract",
            requirements = listOf(
                AnyOfRequirement(
                    id = "testContract.group",
                    criticality = Criticality.REQUIRED,
                    candidates = listOf(
                        unresolvedCandidateExpression
                    )
                )
            )
        )
        }
        '''
        single, anyof, errors = parity.parse_contract_targets(contracts, "testContract")
        self.assertEqual(len(anyof), 0)
        self.assertTrue(any("UNPARSEABLE_ANYOF_CANDIDATE" in e for e in errors), errors)


class TestMutations(unittest.TestCase):
    """Confirm the actual regression tests detect reintroduced parity bugs."""

    def assert_mutation_detected(self, case: unittest.TestCase, attr: str, mutant: Callable) -> None:
        # A failing fixture or an already-broken baseline must fail the mutation test.
        case.debug()
        with patch.object(parity, attr, mutant), self.assertRaises(case.failureException):
            case.debug()

    def test_mutation_package_dot_to_dollar_fails(self) -> None:
        original = parity.resolve_type_expr

        def buggy(expr: str, imports: dict[str, str]) -> str:
            # Reintroduce naive package-dot-to-$ conversion for FQ names without $.
            if "." in expr and "$" not in expr:
                return expr.replace(".", "$").replace("$$", "$")
            return original(expr, imports)

        self.assert_mutation_detected(
            TestJvmTypeNormalization("test_fq_top_level_class"),
            "resolve_type_expr", buggy,
        )

    def test_mutation_remove_duplicate_detection_fails(self) -> None:
        def buggy_record(
            results: dict,
            key: parity.TargetKey,
            value: tuple[str, bool],
            feature_id: str,
            errors: list[str],
        ) -> None:
            # Reintroduce silent overwrite.
            results[key] = value

        self.assert_mutation_detected(
            TestDuplicateContractTarget("test_duplicate_identical_target"),
            "_record_contract_target", buggy_record,
        )

    def test_mutation_unsupported_expression_to_empty_fails(self) -> None:
        def buggy(text: str, imports: dict[str, str]) -> tuple[tuple[str, ...], list[str]]:
            return (), []  # Treat an unsupported expression as an empty list.

        self.assert_mutation_detected(
            TestUnresolvedParameterTypes("test_unsupported_list_expression_fails"),
            "resolve_parameter_list", buggy,
        )

    def test_mutation_orphan_reporting_after_same_base_mismatch_fails(self) -> None:
        original = parity.check_batch

        def buggy(batch, contracts_text, source_root):
            issues = original(batch, contracts_text, source_root)
            for issue in tuple(issues):
                if issue.startswith("PARAMETER_TYPES_MISMATCH:"):
                    issues.append(issue.replace("PARAMETER_TYPES_MISMATCH:", "ORPHAN_PARAMETER_TYPES:", 1))
            return issues

        self.assert_mutation_detected(
            TestDisjointDiagnostics("test_one_mismatch_emits_exactly_one_parameter_types_mismatch"),
            "check_batch", buggy,
        )

    def test_mutation_remove_only_matching_candidate_fails(self) -> None:
        original = parity.parse_contract_targets

        def buggy(text: str, feature_id: str):
            single, anyof, errors = original(text, feature_id)
            modified: list[parity.AnyOfGroup] = []
            for g in anyof:
                modified.append(parity.AnyOfGroup(g.group_id, g.candidates[1:], g.optional))
            return single, modified, errors

        self.assert_mutation_detected(
            TestAnyOfRequirement("test_anyof_satisfied_by_primary_candidate"),
            "parse_contract_targets", buggy,
        )

    def test_mutation_flatten_anyof_to_required_fails(self) -> None:
        original = parity.parse_contract_targets

        def buggy(text: str, feature_id: str):
            single, anyof, errors = original(text, feature_id)
            for g in anyof:
                for c in g.candidates:
                    single[c] = ("REQUIRED", False)
            return single, [], errors

        self.assert_mutation_detected(
            TestAnyOfRequirement("test_anyof_satisfied_by_primary_candidate"),
            "parse_contract_targets", buggy,
        )

    def test_mutation_ignore_anyof_candidate_parameter_types_fails(self) -> None:
        original = parity.check_batch

        def buggy(batch, contracts_text, source_root):
            return [issue for issue in original(batch, contracts_text, source_root)
                    if not issue.startswith("ANYOF_CANDIDATE_MISMATCH:")]

        self.assert_mutation_detected(
            TestAnyOfRequirement("test_anyof_candidate_parameter_types_mismatch"),
            "check_batch", buggy,
        )

    def test_mutation_remove_duplicate_anyof_detection_fails(self) -> None:
        original = parity.parse_contract_targets

        def buggy(text: str, feature_id: str):
            single, anyof, errors = original(text, feature_id)
            # Remove duplicate-candidate diagnostics without fixing the duplicates.
            errors = [e for e in errors if "DUPLICATE_ANYOF_CANDIDATE" not in e]
            return single, anyof, errors

        self.assert_mutation_detected(
            TestAnyOfRequirement("test_duplicate_anyof_candidate"),
            "parse_contract_targets", buggy,
        )

    def test_mutation_downgrade_required_anyof_fails(self) -> None:
        original = parity.parse_contract_targets

        def buggy(text: str, feature_id: str):
            single, anyof, errors = original(text, feature_id)
            modified = [parity.AnyOfGroup(g.group_id, g.candidates, True) for g in anyof]
            return single, modified, errors

        self.assert_mutation_detected(
            TestAnyOfRequirement("test_anyof_criticality_required_preserved"),
            "parse_contract_targets", buggy,
        )


class TestMultiFunctionExtraction(unittest.TestCase):

    def test_extract_function_body_matches_private_helper(self) -> None:
        text = '''
object ExampleHooks {
    @JvmStatic
    fun ExampleHook(lpparam: SystemServerStartingParam) {
        HelperMethod(lpparam.classLoader)
    }

    private fun HelperMethod(cl: ClassLoader) {
        ModuleHelper.findAndHookMethod("com.example.Foo", cl, "bar", object : MethodHook() {})
    }
}
'''
        body, line = parity.extract_function_body(text, "HelperMethod")
        self.assertIn('ModuleHelper.findAndHookMethod("com.example.Foo"', body)
        self.assertGreater(line, 0)

    def test_check_batch_merges_multiple_function_names(self) -> None:
        contracts = '''
        val testContract: HookTargetContract by lazy(kotlin.LazyThreadSafetyMode.NONE) { HookTargetContract(
            featureId = "testContract",
            requirements = listOf(
                SingleTargetRequirement(
                    target = HookTargetSpec(
                        id = "Foo.bar",
                        operation = HookOperation.EXACT_METHOD,
                        className = "com.example.Foo",
                        memberName = "bar",
                        parameterTypes = emptyList()
                    )
                ),
                SingleTargetRequirement(
                    target = HookTargetSpec(
                        id = "Baz.qux",
                        operation = HookOperation.ALL_METHODS_BY_NAME,
                        className = "com.example.Baz",
                        memberName = "qux"
                    ),
                    criticality = Criticality.OPTIONAL
                )
            )
        )
        }
        '''
        production = '''
object ExampleHooks {
    @JvmStatic
    fun ExampleHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethod("com.example.Foo", lpparam.classLoader, "bar", object : MethodHook() {})
        HelperMethod(lpparam.classLoader)
    }

    private fun HelperMethod(cl: ClassLoader) {
        ModuleHelper.hookAllMethodsSilently("com.example.Baz", cl, "qux", object : MethodHook() {})
    }
}
'''

        issues = check_example(contracts, production, ["ExampleHook", "HelperMethod"])
        self.assertEqual(issues, [])


if __name__ == "__main__":
    unittest.main()
