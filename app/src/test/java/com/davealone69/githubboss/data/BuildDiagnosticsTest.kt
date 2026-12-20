package com.davealone69.githubboss.data

import org.junit.Assert.assertEquals
import org.junit.Test

class BuildDiagnosticsTest{
 @Test fun identifiesJavaMismatch(){val f=BuildDiagnostics.analyze("Unsupported class file major version 65").first();assertEquals("java",f.id);assertEquals("HIGH",f.confidence)}
 @Test fun identifiesMissingSdk(){assertEquals("sdk",BuildDiagnostics.analyze("Failed to find target with hash string android-35").first().id)}
 @Test fun unknownFailureIsNotGuessed(){val f=BuildDiagnostics.analyze("unfamiliar compiler crash").first();assertEquals("unknown",f.id);assertEquals("LOW",f.confidence)}
 @Test fun emptyLogRequestsEvidence(){assertEquals("no-log",BuildDiagnostics.analyze("").first().id)}
}