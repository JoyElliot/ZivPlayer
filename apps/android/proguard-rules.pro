# ZivPlayer application-specific R8 rules belong here.
# libass-android's Matroska adapter reads these pinned Media3 fields by name.
-keepclassmembers class androidx.media3.extractor.mkv.MatroskaExtractor {
    androidx.media3.extractor.ExtractorOutput extractorOutput;
    androidx.media3.common.util.ParsableByteArray subtitleSample;
}
