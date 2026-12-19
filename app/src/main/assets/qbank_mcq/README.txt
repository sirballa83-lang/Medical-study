Drop bundled MCQ JSON files (*.json) in this folder.
Each .json file must be a JSON array of items matching the flat VignetteEntity / ermp_vignettes.json schema.
Bump CURRENT_QBANK_MCQ_BUNDLE_VERSION in BundledQBankLoader.kt when adding or updating bundled files so the loader runs once for the new bundle version without overwriting existing rows.
