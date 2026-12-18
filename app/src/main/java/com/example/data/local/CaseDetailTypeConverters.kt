package com.example.data.local

import androidx.room.TypeConverter
import com.example.data.model.CaseDetailJsonCodec
import com.example.data.model.DoseMonitoringSpec
import com.example.data.model.GuidelineMatrixRow
import com.example.data.model.OptionAnalysisItem
import com.example.data.model.ThreeWayBranch

class CaseDetailTypeConverters {

    @TypeConverter
    fun fromStringList(value: List<String>?): String {
        return CaseDetailJsonCodec.encodeDeductiveChain(value.orEmpty())
    }

    @TypeConverter
    fun toStringList(raw: String?): List<String> {
        return CaseDetailJsonCodec.parseStringList(raw.orEmpty())
    }

    @TypeConverter
    fun fromOptionAnalysisList(value: List<OptionAnalysisItem>?): String {
        return CaseDetailJsonCodec.encodeOptionAnalysis(value.orEmpty())
    }

    @TypeConverter
    fun toOptionAnalysisList(raw: String?): List<OptionAnalysisItem> {
        return CaseDetailJsonCodec.parseOptionAnalysis(raw.orEmpty())
    }

    @TypeConverter
    fun fromThreeWayBranch(value: ThreeWayBranch?): String {
        return if (value == null) "{}" else CaseDetailJsonCodec.encodeThreeWay(value)
    }

    @TypeConverter
    fun toThreeWayBranch(raw: String?): ThreeWayBranch? {
        return CaseDetailJsonCodec.parseThreeWay(raw.orEmpty())
    }

    @TypeConverter
    fun fromGuidelineMatrixList(value: List<GuidelineMatrixRow>?): String {
        return CaseDetailJsonCodec.encodeGuidelineMatrix(value.orEmpty())
    }

    @TypeConverter
    fun toGuidelineMatrixList(raw: String?): List<GuidelineMatrixRow> {
        return CaseDetailJsonCodec.parseGuidelineMatrix(raw.orEmpty())
    }

    @TypeConverter
    fun fromDoseMonitoringSpec(value: DoseMonitoringSpec?): String {
        return if (value == null) "{}" else CaseDetailJsonCodec.encodeDoseMonitoring(value)
    }

    @TypeConverter
    fun toDoseMonitoringSpec(raw: String?): DoseMonitoringSpec? {
        return CaseDetailJsonCodec.parseDoseMonitoring(raw.orEmpty())
    }
}
