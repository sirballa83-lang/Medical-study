# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# Preserve stack trace line numbers and generic/annotation metadata needed by R8, Room,
# kotlinx.serialization, and Firestore reflection.
-keepattributes SourceFile,LineNumberTable
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

# ------------------------------------------------------------------------------
# Room database, type converters, entities, DAOs, and query projection rows
# ------------------------------------------------------------------------------
-keep class com.example.data.local.MedMasteryDatabase { *; }
-keep class com.example.data.local.MedMasteryDatabase_Impl { *; }
-keep class com.example.data.local.CaseDetailTypeConverters { *; }

-keep class com.example.data.local.NotebookNoteEntity { *; }
-keep class com.example.data.local.VignetteEntity { *; }
-keep class com.example.data.local.VignetteAttemptEntity { *; }
-keep class com.example.data.local.TestBlockEntity { *; }
-keep class com.example.data.local.WrongAnswerLogEntity { *; }
-keep class com.example.data.local.AnkiCardEntity { *; }
-keep class com.example.data.local.TutorMessageEntity { *; }
-keep class com.example.data.local.DocumentEntity { *; }
-keep class com.example.data.local.DocumentPageEntity { *; }
-keep class com.example.data.local.DocumentBookmarkEntity { *; }
-keep class com.example.data.local.DocumentSummaryEntity { *; }
-keep class com.example.data.local.SearchIndexEntity { *; }
-keep class com.example.data.local.VignetteCaseDetailEntity { *; }
-keep class com.example.data.local.VignetteCitationAuditEntity { *; }
-keep class com.example.data.local.SrsStateV6Entity { *; }
-keep class com.example.data.local.VignetteLeafEntity { *; }
-keep class com.example.data.local.TutorCaseEntity { *; }

-keep interface com.example.data.local.NotebookNoteDao { *; }
-keep interface com.example.data.local.VignetteDao { *; }
-keep interface com.example.data.local.VignetteAttemptDao { *; }
-keep interface com.example.data.local.AnkiCardDao { *; }
-keep interface com.example.data.local.TutorMessageDao { *; }
-keep interface com.example.data.local.TestBlockDao { *; }
-keep interface com.example.data.local.WrongAnswerLogDao { *; }
-keep interface com.example.data.local.DocumentDao { *; }
-keep interface com.example.data.local.DocumentBookmarkDao { *; }
-keep interface com.example.data.local.DocumentSummaryDao { *; }
-keep interface com.example.data.local.SearchIndexDao { *; }
-keep interface com.example.data.local.VignetteCaseDetailDao { *; }
-keep interface com.example.data.local.VignetteCitationAuditDao { *; }
-keep interface com.example.data.local.SrsStateV6Dao { *; }
-keep interface com.example.data.local.VignetteLeafDao { *; }
-keep interface com.example.data.local.TutorCaseDao { *; }

-keep class com.example.data.local.NotebookNoteSearchRow { *; }
-keep class com.example.data.local.SubjectVignetteCount { *; }
-keep class com.example.data.local.SourceVignetteCounts { *; }
-keep class com.example.data.local.VignetteSearchRow { *; }
-keep class com.example.data.local.AnkiSearchRow { *; }
-keep class com.example.data.local.TutorSearchRow { *; }
-keep class com.example.data.local.DocumentSearchRow { *; }
-keep class com.example.data.local.LeafVignetteSummary { *; }

# ------------------------------------------------------------------------------
# kotlinx.serialization models used in QuestionBankModels / Room TypeConverters
# ------------------------------------------------------------------------------
-keep class com.example.data.model.OptionAnalysisItem { *; }
-keep class com.example.data.model.OptionAnalysisItem$Companion { *; }
-keep class com.example.data.model.OptionAnalysisItem$$serializer { *; }

-keep class com.example.data.model.ThreeWayBranch { *; }
-keep class com.example.data.model.ThreeWayBranch$Companion { *; }
-keep class com.example.data.model.ThreeWayBranch$$serializer { *; }

-keep class com.example.data.model.GuidelineMatrixRow { *; }
-keep class com.example.data.model.GuidelineMatrixRow$Companion { *; }
-keep class com.example.data.model.GuidelineMatrixRow$$serializer { *; }

-keep class com.example.data.model.DoseMonitoringSpec { *; }
-keep class com.example.data.model.DoseMonitoringSpec$Companion { *; }
-keep class com.example.data.model.DoseMonitoringSpec$$serializer { *; }

-keep class com.example.data.model.CitationWarningItem { *; }
-keep class com.example.data.model.CitationWarningItem$Companion { *; }
-keep class com.example.data.model.CitationWarningItem$$serializer { *; }

# ------------------------------------------------------------------------------
# Firebase Firestore document models deserialized via toObject / toObjects
# ------------------------------------------------------------------------------
-keep class com.example.data.remote.FirestoreUserProfile { *; }
-keep class com.example.data.remote.FirestoreAttempt { *; }
-keep class com.example.data.remote.FirestoreNote { *; }
-keep class com.example.data.remote.FirestoreVignette { *; }
-keep class com.example.data.remote.FirestoreAnkiCard { *; }
-keep class com.example.data.remote.FirestoreTutorMessage { *; }

# ------------------------------------------------------------------------------
# Anki WebView JavaScript interface & Zstd JNI decompression (reflection/JNI)
# ------------------------------------------------------------------------------
-keepclassmembers class com.example.ui.components.CardHeightBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.github.luben.zstd.ZstdInputStream { *; }
-keep class com.github.luben.zstd.ZstdInputStreamNoFinalizer { *; }
-keep class com.github.luben.zstd.Zstd { *; }
-keep class com.github.luben.zstd.ZstdException { *; }
-keep class com.github.luben.zstd.util.Native { *; }

# ------------------------------------------------------------------------------
# PDFBox-Android classes invoked during PDF extraction & page splitting
# ------------------------------------------------------------------------------
-keep class com.tom_roush.pdfbox.android.PDFBoxResourceLoader { *; }
-keep class com.tom_roush.pdfbox.io.MemoryUsageSetting { *; }
-keep class com.tom_roush.pdfbox.pdmodel.PDDocument { *; }
-keep class com.tom_roush.pdfbox.text.PDFTextStripper { *; }
# PDFBox-Android optionally references JP2000 codec classes that are not bundled in this project.
-dontwarn com.gemalto.jp2.JP2Decoder
-dontwarn com.gemalto.jp2.JP2Encoder
