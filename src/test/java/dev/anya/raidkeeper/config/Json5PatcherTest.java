package dev.anya.raidkeeper.config;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Json5PatcherTest {
    private static KeeperValues changed() {
        return new KeeperValues(false, false, Map.of("minecraft:the_end", 512),
                Map.of("minecraft:the_end", List.of(0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0)));
    }

    @Test
    void onlyControlledValueSpansChangeAndUnrelatedRulesRemainByteExact() {
        String source = """
                // Keep this administrator note: Anya’s raid rules.
                {
                  "reset_time": 7200,  // unrelated timer stays as written
                  enable_spawning /* keep the key comment */: true /* keep trailing comment */,
                  "can_break": true,
                  'dimension_spawn_rate': {"minecraft:overworld": 256},
                  "reward_distribution": 'random',
                  dimension_tier_weights: {'minecraft:overworld': [9, 15, 25, 25, 20, 5, 1]},
                  "future_unknown_setting": { nested: ['text with } ] // delimiters', {enable_spawning: true}] },
                }
                // Preserve this last comment too.
                """;
        String expected = """
                // Keep this administrator note: Anya’s raid rules.
                {
                  "reset_time": 7200,  // unrelated timer stays as written
                  enable_spawning /* keep the key comment */: false /* keep trailing comment */,
                  "can_break": false,
                  'dimension_spawn_rate': {"minecraft:the_end":512},
                  "reward_distribution": 'random',
                  dimension_tier_weights: {"minecraft:the_end":[0.0,1.0,0.0,0.0,0.0,0.0,0.0]},
                  "future_unknown_setting": { nested: ['text with } ] // delimiters', {enable_spawning: true}] },
                }
                // Preserve this last comment too.
                """;

        assertEquals(expected, Json5Patcher.patch(source, changed()));
    }

    @Test
    void unicodeBomWindowsLineEndingsAndAdjacentCommentsSurvive() {
        String source = "\uFEFF{\r\n enable_spawning:true/*a*/,can_break:true,//b\r\n"
                + "dimension_spawn_rate:{},dimension_tier_weights:{},\r\n"
                + "label:'Pokémon 🌙',unknown:-0xA,\r\n}\r\n";
        String expected = "\uFEFF{\r\n enable_spawning:false/*a*/,can_break:false,//b\r\n"
                + "dimension_spawn_rate:{\"minecraft:the_end\":512},"
                + "dimension_tier_weights:{\"minecraft:the_end\":[0.0,1.0,0.0,0.0,0.0,0.0,0.0]},\r\n"
                + "label:'Pokémon 🌙',unknown:-0xA,\r\n}\r\n";
        assertEquals(expected, Json5Patcher.patch(source, changed()));
    }

    @Test
    void escapedQuotesAndEscapedControlledKeysAreHandledStructurally() {
        String source = "{\"enable_\\u0073pawning\":true,can_break:true,"
                + "dimension_spawn_rate:{},dimension_tier_weights:{},"
                + "notes:'a \\'quoted\\' string, } /* not comments */',"
                + "other:\"backslash \\\\ and quote \\\" // still string\"}";
        String patched = Json5Patcher.patch(source, changed());
        assertTrue(patched.startsWith("{\"enable_\\u0073pawning\":false,can_break:false,"));
        assertTrue(patched.endsWith("notes:'a \\'quoted\\' string, } /* not comments */',"
                + "other:\"backslash \\\\ and quote \\\" // still string\"}"));
    }

    @Test
    void duplicateControlledKeysAreRejectedEvenWithEscapedAliases() {
        for (String alias : List.of("enable_spawning", "'enable_spawning'", "\"enable_\\u0073pawning\"",
                "enable_\\u0073pawning")) {
            String source = base().replace("}", "," + alias + ":false}");
            // base() uses scalar map values with no inner object braces for this duplicate fixture.
            assertThrows(IllegalArgumentException.class, () -> Json5Patcher.patch(source, changed()), alias);
        }
    }

    @Test
    void missingFieldIsAnErrorRatherThanAnImplicitMigration() {
        String source = "{enable_spawning:true,can_break:true,dimension_spawn_rate:{}}";
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> Json5Patcher.patch(source, changed()));
        assertTrue(error.getMessage().contains("dimension_tier_weights"));
    }

    @Test
    void malformedDocumentsNeverProduceAReplacement() {
        List<String> invalid = List.of(
                "[]",
                base() + "{}",
                base().substring(0, base().length() - 1),
                base().replace("true", "truth"),
                base().replace("true", "01"),
                base().replace("true", "[1,,2]"),
                base().replace("true", "[1,2}"),
                base().replace("true", "{a: [1,2]} trailing"),
                base().replace("true", "'unterminated"),
                base().replace("true", "'raw\nnewline'"),
                base().replace("true", "'bad\\u00xx'"),
                base().replace("true", "/* never closed"),
                base().replace("can_break:", "can_break "),
                base().replace("enable_spawning:", ":")
        );
        for (String source : invalid) {
            assertThrows(IllegalArgumentException.class, () -> Json5Patcher.patch(source, changed()), source);
        }
    }

    @Test
    void commentsWithFieldNamesAndNestedFieldsDoNotCountAsTopLevelFields() {
        String source = "{ // enable_spawning: true\n"
                + "unknown:{enable_spawning:true},can_break:true,"
                + "dimension_spawn_rate:{},dimension_tier_weights:{}}";
        assertThrows(IllegalArgumentException.class, () -> Json5Patcher.patch(source, changed()));
    }

    @Test
    void excessiveNestingAndOversizedInputAreRejectedBeforeEditing() {
        String nesting = "[".repeat(70) + "0" + "]".repeat(70);
        assertThrows(IllegalArgumentException.class,
                () -> Json5Patcher.patch(base().replace("true", nesting), changed()));
        assertThrows(IllegalArgumentException.class,
                () -> Json5Patcher.patch(" ".repeat(2 * 1024 * 1024) + base(), changed()));
    }

    @Test
    void trailingCommaAndStringLineContinuationsDoNotConfuseTheLexer() {
        String source = "{enable_spawning:true,can_break:true,dimension_spawn_rate:{},"
                + "dimension_tier_weights:{},note:'continued\\\r\nline',extra:[1,+2,.5,5.,],}";
        String result = Json5Patcher.patch(source, changed());
        assertTrue(result.endsWith("note:'continued\\\r\nline',extra:[1,+2,.5,5.,],}"));
    }

    /** Values need not be semantically native-valid; the patcher tests syntax, the caller uses Jankson. */
    private static String base() {
        return "{enable_spawning:true,can_break:true,dimension_spawn_rate:null,dimension_tier_weights:null}";
    }
}
