package com.example.data.local

import com.example.data.model.ExternalResourceLink
import com.example.data.model.InternalGuidelineDoc
import com.example.data.model.NotebookSpec
import com.example.data.model.SubjectTrack

object SeedNotebookData {

    val externalResources: List<ExternalResourceLink> = listOf(
        ExternalResourceLink(
            id = "res_perplexity",
            title = "Perplexity Medical Search",
            category = "External Research",
            description = "Rapid literature & 2025-2026 guideline cross-verification.",
            url = "https://www.perplexity.ai"
        ),
        ExternalResourceLink(
            id = "res_medscape",
            title = "Medscape Reference",
            category = "External Research",
            description = "Drug dosing, renal adjustments, and emergency monographs.",
            url = "https://reference.medscape.com"
        ),
        ExternalResourceLink(
            id = "res_who",
            title = "WHO Consolidated Guidelines",
            category = "International / ERMP",
            description = "WHO 2025 PPH (E-MOTIVE), HIV/TB, Malaria, IMNCI, and EML.",
            url = "https://www.who.int/publications/guidelines"
        ),
        ExternalResourceLink(
            id = "res_efda",
            title = "Ethiopian STG & EFDA Portal",
            category = "Ethiopian Protocol",
            description = "Ethiopian Standard Treatment Guidelines (4th Ed. / 2021) & EML.",
            url = "https://www.efda.gov.et"
        ),
        ExternalResourceLink(
            id = "res_acc",
            title = "ACC / AHA Clinical Guidelines",
            category = "USMLE Step 3",
            description = "ACS, HFrEF GDMT, Stroke, and Valvular Heart Disease updates.",
            url = "https://www.acc.org/guidelines"
        ),
        ExternalResourceLink(
            id = "res_facs",
            title = "ACS ATLS Trauma Resources",
            category = "Surgery / ATLS",
            description = "ATLS 11th Edition trauma resuscitation and airway algorithms.",
            url = "https://www.facs.org/quality-programs/trauma/education/advanced-trauma-life-support/"
        )
    )

    val internalGuidelines: List<InternalGuidelineDoc> = listOf(
        InternalGuidelineDoc(
            id = "doc_ermp_papers",
            title = "ERMP (2019-2022) & EMLE 2021 QBank",
            category = "ERMP 2027 Core",
            summary = "Consolidated third-order vignettes & full Socratic 5-phase case analyses across 1,407 QBank asset cases (599 ERMP 2019-2021 + 140 ERMP 2022 + 668 EMLE 2021; 1,417 total base vignettes with 10 Step 3 core cases).",
            keyHighlights = listOf(
                "EMLE 2021 Upgraded Socratic Bank (668 cases, Sep1-Oct5): Individually authored clinical probes, deductive chains, option-by-option distractor audits, 3-column Phase 4 Ethiopian STG vs. international guideline matrices, and cross-system transfer follow-ups.",
                "ERMP 2022 v2 Clinical Set (140 5-option cases, Q1-Q137 & U1-U12): Bespoke 5-phase reasoning chains & option-by-option distractor audits covering White-Coat vs Masked HTN, Salbutamol rescue vs Prednisolone in acute asthma, Nephrogenic DI, MgSO4 eclampsia prophylaxis, HIV VL <1000 vaginal delivery, and EGD-first for melena.",
                "ERMP 2019-2021 Recall & Core Archive (599 cases): Full Ethiopian STG 2021, ACC/AHA, ACOG, ATLS 11th Ed., and WHO protocol cross-audits."
            )
        ),
        InternalGuidelineDoc(
            id = "doc_ethiopian_stg_ethics",
            title = "Ethiopian STG (2021 / 4th Ed.) & 2025 Ethics Proclamation",
            category = "Local Protocol & Ethics",
            summary = "Mandatory local clinical and medico-legal benchmarks governing Ethiopian residency practice and ERMP 2027.",
            keyHighlights = listOf(
                "2025 Ethiopian Health Ethics Proclamation: Passive euthanasia (withdrawal/withholding of life-sustaining treatment) strictly requires documented agreement of 3 qualified medical professionals alongside surrogate/advance directive verification.",
                "STG 2021 Malaria: Parenteral artesunate (2.4 mg/kg at 0, 12, 24h) for severe malaria; artemether-lumefantrine (Coartem) + single-dose primaquine for uncomplicated P. falciparum.",
                "STG 2021 OB/GYN: Magnesium sulfate Pritchard/Zuspan for severe preeclampsia/eclampsia; IV calcium gluconate 1 g for loss of DTRs or RR <16/min."
            )
        ),
        InternalGuidelineDoc(
            id = "doc_ermp_usmle_mcq",
            title = "ERMP & USMLE Prep: Challenging MCQs",
            category = "Clinical Reasoning",
            summary = "Third-order clinical reasoning framework (Vignette -> Diagnosis -> Next Best Step) calibrated to Step 3, INI-CET, and ERMP.",
            keyHighlights = listOf(
                "Always separate Most Appropriate Initial Step (stabilization/ABCDE) from Next Best Step in Management (definitive intervention) and Most Accurate Confirmatory Test.",
                "Watch for mistimed steps: CT before stabilization in unstable trauma, LP before CT with papilledema, nitrates in RVMI, or apneic RSI in severe DKA."
            )
        ),
        InternalGuidelineDoc(
            id = "doc_modern_pedagogy",
            title = "Modernizing Medical Pedagogy & OnCourse Engine",
            category = "Pedagogy Blueprint",
            summary = "5-Phase OnCourse Revision Architecture (Probe, Solve, Audit, Revision, Synapses) combined with Harrison's 21st & ATLS 11th Edition.",
            keyHighlights = listOf(
                "Phase 1 Probe: Active Socratic cue before options prevent premature closure.",
                "Phase 2-3 Solve & Audit: Deductive chain + explicit Confusion Clarification for all 4 incorrect distractors.",
                "Phase 4-5 Revision & Synapses: High-yield comparison tables + cross-system mechanism links."
            )
        ),
        InternalGuidelineDoc(
            id = "doc_atls_harrisons",
            title = "ATLS 11th Ed. & Harrison's 21st Ed. Standards",
            category = "International Benchmark",
            summary = "Primary international benchmarks for trauma resuscitation, internal medicine GDMT, and critical care cutoffs.",
            keyHighlights = listOf(
                "ATLS 11th Ed.: X-ABCDE (exsanguinating hemorrhage control first), permissive hypotension in hemorrhagic shock, 1:1:1 balanced blood products, TXA within 3h.",
                "Harrison's 21st Ed.: Quadruple HFrEF GDMT (ARNI + Beta-blocker + MRA + SGLT2i), IV alteplase <=4.5h (selected mismatch up to 9h), Wallenberg vertebral > PICA."
            )
        )
    )

    val notebookSpecs: List<NotebookSpec> = listOf(
        NotebookSpec(
            id = "01_IM_Cardio_Pulm_CritCare_Neuro",
            title = "01. IM: Cardio, Pulm, Crit Care & Neuro",
            subtitle = "Harrison's 21st / ACC-AHA / GOLD / GINA / Stroke",
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            coreBooks = listOf("Harrison's 21st Ed. (Cardio, Pulm, CritCare, Neuro)", "Master the Boards USMLE Step 3"),
            guidelines = listOf("ACC/AHA ACS & HF", "GOLD ABE & GINA 2026", "AHA/ASA Stroke", "Ethiopian STG 4th Ed."),
            openAccessUrls = listOf("https://acc.org", "https://goldcopd.org", "https://ginasthma.org", "https://efda.gov.et"),
            batch1Count = 12,
            batch2Count = 2,
            systemPrompt = "Act as an Internal Medicine attending fluent in USMLE Step 3 & ERMP 2027. Audit unverified transcripts against ACC/AHA, GOLD, GINA, Harrison's 21st, and Ethiopian STG. Distinguish Initial Step vs Next Best Step vs Confirmatory Test."
        ),
        NotebookSpec(
            id = "02_IM_Infectious_Diseases",
            title = "02. IM: Infectious Diseases",
            subtitle = "IDSA / WHO Malaria & TB / Ethiopian HIV & STG",
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            coreBooks = listOf("Harrison's 21st Ed. (Infectious Diseases)", "Tropical Medicine Clinical Pearls"),
            guidelines = listOf("Ethiopian HIV/TB/Malaria Guidelines", "IDSA CAP/IE/MRSA", "WHO Consolidated Malaria"),
            openAccessUrls = listOf("https://idsociety.org", "https://who.int", "https://efda.gov.et"),
            batch1Count = 12,
            batch2Count = 2,
            systemPrompt = "Audit ID recall notes against IDSA, WHO, and Ethiopian National HIV/TB/Malaria Guidelines. Emphasize ART timing in TB/cryptococcal meningitis (IRIS), BPaLM toxicities, and endemic mycoses."
        ),
        NotebookSpec(
            id = "03_IM_Nephro_Endo_Rheum",
            title = "03. IM: Nephro, Endo & Rheum",
            subtitle = "KDIGO / ADA 2026 / ACR-EULAR / Harrison's 21st",
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            coreBooks = listOf("Harrison's 21st Ed. (Renal, Endo, Rheum)", "MTB Step 3"),
            guidelines = listOf("KDIGO AKI/CKD/GN", "ADA Standards of Care", "ACR/EULAR Vasculitis & SLE"),
            openAccessUrls = listOf("https://kdigo.org", "https://diabetesjournals.org", "https://rheumatology.org"),
            batch1Count = 12,
            batch2Count = 2,
            systemPrompt = "Enforce electrolyte correction safety limits (Na+ ODS, K+ stabilization, DKA/HHS), emergent dialysis triggers (AEIOU), MEN syndromes, and KDIGO GN/CKD therapies."
        ),
        NotebookSpec(
            id = "04_IM_GI_Heme_Onc",
            title = "04. IM: GI, Hepatology, Heme & Onc",
            subtitle = "AASLD / ACG / ASH / Harrison's 21st",
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            coreBooks = listOf("Harrison's 21st Ed. (GI, Liver, Heme/Onc)", "MTB Step 3"),
            guidelines = listOf("AASLD Cirrhosis/HBV/MASH", "ACG UGIB/Pancreatitis/IBD", "ASH VTE & Transfusion"),
            openAccessUrls = listOf("https://aasld.org", "https://gi.org", "https://hematology.org"),
            batch1Count = 12,
            batch2Count = 2,
            systemPrompt = "Audit GI/Heme blocks: UGIB sequencing, acute severe UC vs perforation, TACO vs TRALI, CML/APML/CLL/Myeloma diagnostics, and cancer-associated VTE."
        ),
        NotebookSpec(
            id = "05_Surgery",
            title = "05. Surgery & Trauma",
            subtitle = "ATLS 11th Ed. / WSES / Sabiston / Bailey & Love",
            subjectTrack = SubjectTrack.SURGERY,
            coreBooks = listOf("Sabiston Textbook of Surgery", "Bailey & Love's Short Practice of Surgery"),
            guidelines = listOf("ATLS 11th Ed.", "WSES Acute Abdomen", "AJCC 8th TNM", "EAU Trauma"),
            openAccessUrls = listOf("https://facs.org", "https://wses.org.uk", "https://uroweb.org"),
            batch1Count = 11,
            batch2Count = 2,
            systemPrompt = "Enforce ATLS 11th Ed. X-ABCDE trauma sequencing, Damage Control Resuscitation (1:1:1, permissive hypotension), surgical abdomen triage, and Ethiopian sigmoid volvulus / hydatid care."
        ),
        NotebookSpec(
            id = "06_Pediatrics",
            title = "06. Pediatrics & PICU",
            subtitle = "AAP NRP / WHO Pocket Book / Ethiopian IMNCI & SAM",
            subjectTrack = SubjectTrack.PEDIATRICS,
            coreBooks = listOf("Nelson Essentials of Pediatrics", "OP Ghai Essential Pediatrics"),
            guidelines = listOf("AAP NRP 8th Ed.", "WHO Pocket Book", "Ethiopian IMNCI & SAM", "Surviving Sepsis Pediatric"),
            openAccessUrls = listOf("https://who.int", "https://aap.org"),
            batch1Count = 10,
            batch2Count = 4,
            systemPrompt = "Audit weight-based pediatric resuscitation: DKA peri-intubation hyperventilation, post-ROSC normothermia 36-37.5C, collapsed neonate SCAMS (PGE1), bronchiolitis HFNC->CPAP, and SAM hypoglycemia."
        ),
        NotebookSpec(
            id = "07_Obstetrics_and_Gynecology",
            title = "07. Obstetrics & Gynecology",
            subtitle = "ACOG / WHO 2025 PPH E-MOTIVE / FIGO / Ethiopian STG",
            subjectTrack = SubjectTrack.GYNOBS,
            coreBooks = listOf("Beckmann & Ling's OB/GYN", "Williams Obstetrics"),
            guidelines = listOf("ACOG Practice Bulletins", "WHO 2025 PPH E-MOTIVE (>=300 mL)", "FIGO Staging"),
            openAccessUrls = listOf("https://acog.org", "https://who.int", "https://figo.org"),
            batch1Count = 8,
            batch2Count = 1,
            systemPrompt = "Enforce WHO 2025 PPH triggers (>=300 mL + instability -> E-MOTIVE), MgSO4 toxicity reversal (Ca gluconate 1 g), shoulder dystocia, PAS, and BEmONC/CEmONC pathways."
        ),
        NotebookSpec(
            id = "08_Pharmacology",
            title = "08. Clinical Pharmacology",
            subtitle = "Katzung / FDA 2024-2026 Approvals / WHO & Ethiopian EML",
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            coreBooks = listOf("Katzung Basic & Clinical Pharmacology", "KD Tripathi Pharmacology"),
            guidelines = listOf("WHO & Ethiopian EML", "FDA 2024-2026 Novel Drugs (Suzetrigine, Resmetirom, Nirsevimab)"),
            openAccessUrls = listOf("https://who.int", "https://fda.gov"),
            batch1Count = 8,
            batch2Count = 1,
            systemPrompt = "Verify pharmacogenomics (CYP2C19 clopidogrel, HLA-B*58:01 allopurinol), digoxin PK/Digibind, novel drug mechanisms (NaV1.8 suzetrigine, THR-beta resmetirom), and Ethiopian EML alternatives."
        ),
        NotebookSpec(
            id = "09_Pathology_and_Microbiology",
            title = "09. Pathology & Microbiology",
            subtitle = "Robbins / Sastry / KDIGO GN / NACO 2024 STI Kits",
            subjectTrack = SubjectTrack.MISCELLANEOUS,
            coreBooks = listOf("Robbins Pathologic Basis of Disease", "Apurba Sastry Medical Microbiology"),
            guidelines = listOf("IDSA AMR", "NACO 2024 STI Kits 1-8", "WHO Parasite Lifecycles"),
            openAccessUrls = listOf("https://cdc.gov", "https://idsociety.org"),
            batch1Count = 12,
            batch2Count = 2,
            systemPrompt = "Contrast glomerular IF/EM (PSGN vs IgAN vs RPGN vs Alport basket-weave), acid-fast % concentrations, NDM-1/VRE resistance, Talaromyces transverse fission, and NACO Kit 8 Brown."
        ),
        NotebookSpec(
            id = "10_Radiology_and_Anesthesia",
            title = "10. Radiology & Anesthesia",
            subtitle = "ACR Contrast Manual / ASRA LAST / ARDSNet / ACLS",
            subjectTrack = SubjectTrack.MISCELLANEOUS,
            coreBooks = listOf("Miller's Basics of Anesthesia", "Radiology Spotters & Physics"),
            guidelines = listOf("ACR Gadolinium Class I vs II", "ASRA LAST Protocol", "ARDSNet Ventilation"),
            openAccessUrls = listOf("https://acr.org", "https://asra.com", "https://heart.org"),
            batch1Count = 12,
            batch2Count = 1,
            systemPrompt = "Verify radiation/contrast safety (eGFR <30 NSF linear vs macrocyclic), dibucaine <20 pseudocholinesterase, Amsorb vs soda lime, CJD DWI signs, and bedside eFAST adaptations."
        ),
        NotebookSpec(
            id = "11_Ortho_ENT_Ophthalmology",
            title = "11. Orthopedics, ENT & Ophthalmology",
            subtitle = "AAOS / AAO / AAO-HNS / WHO SAFE Trachoma",
            subjectTrack = SubjectTrack.OPHTHALMOLOGY,
            coreBooks = listOf("Apley's / Maheshwari Ortho", "Dhingra ENT", "Khurana Ophthalmology"),
            guidelines = listOf("AAOS Supracondylar & Compartment Syndrome", "AAO PPP", "AAO-HNS Airway"),
            openAccessUrls = listOf("https://aaos.org", "https://aao.org", "https://entnet.org"),
            batch1Count = 14,
            batch2Count = 2,
            systemPrompt = "Audit sight- and limb-saving priorities: pink pulseless supracondylar closed reduction, Terrible Triad, Essex-Lopresti, congenital glaucoma (no brimonidine), parapharyngeal vs peritonsillar abscess."
        ),
        NotebookSpec(
            id = "12_Dermatology_and_Psychiatry",
            title = "12. Dermatology, Psychiatry & Ethics",
            subtitle = "DSM-5-TR / APA / AAD / WHO Leprosy & 2025 Ethics Proclamation",
            subjectTrack = SubjectTrack.PSYCHIATRY,
            coreBooks = listOf("Kaplan & Sadock Psychiatry", "Rook's / Khanna Dermatology"),
            guidelines = listOf("2025 Ethiopian Health Ethics Proclamation", "WHO Leprosy MDT", "APA Guidelines"),
            openAccessUrls = listOf("https://who.int", "https://aad.org", "https://psychiatry.org"),
            batch1Count = 17,
            batch2Count = 2,
            systemPrompt = "Enforce 2025 Ethiopian Ethics Proclamation (3-professional agreement for passive euthanasia), capacity assessment in Cotard/psychotic depression, SJS/TEN vs DRESS, and leprosy MDT."
        ),
        NotebookSpec(
            id = "13_PSM_Forensic_and_Basic_Sciences",
            title = "13. PSM, Forensic, Toxicology & Basic Sciences",
            subtitle = "USPSTF / Ethiopian EPI & IDSR / Toxicology / Anat & Biochem",
            subjectTrack = SubjectTrack.MISCELLANEOUS,
            coreBooks = listOf("Park's PSM", "Reddy's Forensic & Toxicology", "First Aid Basic Sciences"),
            guidelines = listOf("USPSTF Grade A & B", "WHO & Ethiopian EPI/IDSR", "Mass Casualty MITTS"),
            openAccessUrls = listOf("https://uspreventiveservicestaskforce.org", "https://who.int"),
            batch1Count = 17,
            batch2Count = 5,
            systemPrompt = "Audit USPSTF cutoffs, biostatistics (Type I error, NPV, funnel plots), clinical toxicology (fomepizole vs ethanol, carbamate no pralidoxime, BAL CIs), biochemistry IEMs, and high-yield anatomy."
        )
    )

    val seedNotes: List<NotebookNoteEntity> = listOf(
        NotebookNoteEntity(
            id = "note_01_cardio_neuro",
            notebookId = "01_IM_Cardio_Pulm_CritCare_Neuro",
            subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
            title = "RVMI, ARVC, Transverse Myelitis vs. GBS & Stroke Windows",
            speakerFaculty = "Dr. Deepak Marwah + Harrison's 21st / AHA-ASA Audit",
            examFocus = "USMLE Step 3, ERMP 2027, NEET-PG, INI-CET",
            primaryTopics = "ARVC epsilon waves, RVMI preload saline, GBS Brighton FAME, Stroke <=4.5h vs 4.5-9h perfusion mismatch",
            auditFlag = "[UNVERIFIED TRANSCRIPT — AUDITED AGAINST HARRISON'S 21ST & AHA/ASA]",
            confidenceTag = "HIGH",
            cleanedMarkdown = """
                ### Cardiology (Harrison's 21st / ACC-AHA)
                - **ARVC/ARVD:** Young athlete with VF arrest -> **epsilon wave** (terminal QRS notching in V1-V3) without LVH; desmosomal protein defect causing fibrofatty RV replacement.
                - **Inferior/RV MI:** II, III, aVF STE + **V4R STE** + hypotension + high JVP + clear lungs. **Avoid nitrates and beta-blockers**; give cautious **IV 0.9% NS bolus** -> immediate primary PCI (or fibrinolysis <=30m if no cath lab in Ethiopian STG).
                - **Post-MI Acute MR:** Day 3 post-inferior MI with shock, pulmonary edema, apical systolic murmur -> posteromedial papillary muscle rupture.
                
                ### Neurology
                - **Transverse Myelitis vs. GBS:** Sharp **sensory level**, radicular girdle pain, and **early urinary incontinence** = transverse myelitis (urgent spine MRI + high-dose IV methylprednisolone). GBS (Brighton FAME) is ascending, monophasic, without sharp sensory level -> EDX first, IVIG = plasmapheresis.
                - **Parkinson Complications:** Peak-dose dyskinesia -> **amantadine** (NMDA antagonist). Wearing-off -> COMT/MAO-B inhibitors, **istradefylline** (A2A), or SC apomorphine.
                - **AIS Thrombolysis Window:** Standard IV alteplase/tenecteplase **<=4.5 hours** [HIGH]; 4.5-9 hours applies ONLY to wake-up/unknown-onset stroke with salvageable CT perfusion / DWI-FLAIR MRI mismatch [CHECK]. BP must be <185/110 mmHg before lysis.
            """.trimIndent(),
            auditCorrectionNote = "Audited transcript claim of '9-hour thrombolysis limit': clarified standard <=4.5h vs EXTEND/WAKE-UP mismatch 4.5-9h criteria."
        ),
        NotebookNoteEntity(
            id = "note_02_id_tropical",
            notebookId = "02_IM_Infectious_Diseases",
            subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
            title = "HIV OI Timing, Talaromyces marneffei, BPaLM & Ethiopian Malaria/TB",
            speakerFaculty = "Batch 2 ID Consolidation + Ethiopian STG 2021 / WHO Audit",
            examFocus = "ERMP 2027, USMLE Step 3, INI-CET",
            primaryTopics = "TLD ART, CPT CD4 <350, CrAg LFA, BPaLM linezolid neuritis, Artesunate severe malaria",
            auditFlag = "[VERIFIED AGAINST ETHIOPIAN STG 2021, WHO & IDSA]",
            confidenceTag = "HIGH",
            cleanedMarkdown = """
                ### HIV & Opportunistic Infections
                - **Immediate ART (TLD):** Start TDF + 3TC + DTG once active TB & cryptococcal meningitis excluded. Baseline viral load is NOT required before starting (check at 6 months).
                - **Cryptococcal Meningitis:** High opening pressure + soap-bubble basal ganglia -> **CSF CrAg LFA** (superior to India ink). Delay ART **4-6 weeks** after starting AmB + flucytosine to prevent fatal IRIS.
                - **Talaromyces marneffei:** CD4 <100 + umbilicated papules + bamboo rat exposure -> 25C SDA **red diffusible pigment** + **oval yeast dividing by transverse fission (central septum)** -> IV liposomal AmB -> itraconazole.
                
                ### Ethiopian STG 2021 & MDR-TB
                - **Severe Malaria (STG 2021):** IV/IM **artesunate 2.4 mg/kg** at 0, 12, 24h then daily until oral tolerance -> full 3-day Coartem + single low-dose primaquine (0.25 mg/kg) for *P. falciparum*.
                - **BPaLM Linezolid Toxicity:** Optic neuritis or severe neuropathy -> **permanently discontinue linezolid** (do not rechallenge).
            """.trimIndent(),
            auditCorrectionNote = "Cross-checked NACO Kit 8 Brown (cefixime 800 mg STAT + doxycycline 100 mg BID x 7d) and Ethiopian STG severe malaria artesunate dosing."
        ),
        NotebookNoteEntity(
            id = "note_03_nephro_endo",
            notebookId = "03_IM_Nephro_Endo_Rheum",
            subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
            title = "Electrolyte Safety Limits, KDIGO Cardiorenal & MEN Syndromes",
            speakerFaculty = "Harrison's 21st / KDIGO / ADA Standards",
            examFocus = "USMLE Step 3, ERMP 2027, NEET-PG",
            primaryTopics = "Hyponatremia ODS limit, Hyperkalemia sequence, MEN 2B vs 1/4, Sjogren lymphoma predictors",
            auditFlag = "[GUIDELINE VERIFIED — KDIGO / ADA / HARRISON'S 21ST]",
            confidenceTag = "HIGH",
            cleanedMarkdown = """
                ### Nephrology & Electrolytes
                - **Hyponatremia Overcorrection:** Limit serum Na+ rise to **<=8 mEq/L in 24 hours** (4-6 mEq/L in high ODS risk: alcoholism, malnutrition, hypokalemia). Severe seizures/coma -> 3% NaCl 100 mL bolus over 10 min.
                - **Hyperkalemia Sequence:** (1) IV calcium gluconate (membrane stabilization if ECG changes); (2) Regular insulin 10U + D50W + nebulized albuterol (shift); (3) Loop diuretic / patiromer / SZC / hemodialysis (elimination).
                - **Emergent Dialysis (AEIOU):** Acidosis (refractory pH <7.1), Electrolytes (refractory K+ >6.5), Intoxications (methanol/EG/Li/salicylates), Overload (refractory pulmonary edema), Uremia (pericarditis/encephalopathy).
                
                ### Endocrinology & Rheumatology
                - **MEN 2B (RET codon 918):** Marfanoid habitus, medullary thyroid CA, pheochromocytoma, **mucosal neuromas** — NO parathyroid adenoma. Always rule out/block pheochromocytoma (alpha-blockade BEFORE beta-blockade) prior to thyroidectomy.
                - **Sjogren Syndrome Lymphoma:** Highest NHL risk (**MALT lymphoma**); persistent parotid swelling, low C4, mixed cryoglobulinemia. Sudden drop in RF/cryoglobulins warns of malignant conversion.
            """.trimIndent(),
            auditCorrectionNote = "Verified hypercalcemic crisis avoids routine loop diuretics unless volume overload develops (Harrison's 21st)."
        ),
        NotebookNoteEntity(
            id = "note_04_gi_heme",
            notebookId = "04_IM_GI_Heme_Onc",
            subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
            title = "Variceal UGIB, APML Differentiation Syndrome, CML & Cancer VTE",
            speakerFaculty = "AASLD / ACG / ASH / Dr. Deepak Marwah",
            examFocus = "USMLE Step 3, ERMP 2027, INI-CET",
            primaryTopics = "UGIB resuscitation, Toxic megacolon, APML ATRA/ATO, CML FISH/RT-qPCR, Apixaban in GI cancer",
            auditFlag = "[GUIDELINE VERIFIED — AASLD / ACG / ASH]",
            confidenceTag = "HIGH",
            cleanedMarkdown = """
                ### GI & Hepatology
                - **Variceal UGIB:** Airway + restrictive transfusion (Hb <7 g/dL) + IV **octreotide** + IV **ceftriaxone** -> EGD band ligation within 12h.
                - **Acute Severe UC & Toxic Megacolon (>6 cm):** IV corticosteroids (contraindicated if perforated!). If refractory at 3-5 days -> **subtotal colectomy + end ileostomy** (never acute IPAA).
                
                ### Hematology & Oncology
                - **APML (AML-M3):** t(15;17) PML-RARA + DIC -> **ATRA + arsenic trioxide**. Watch for **differentiation syndrome** (fever, dyspnea, pulmonary infiltrates) -> treat immediately with **IV dexamethasone 10 mg BID**.
                - **CML:** Massive splenomegaly, low LAP, high vitamin B12, t(9;22) BCR-ABL1 (diagnose via FISH; monitor via RT-qPCR). Leukostasis (TLC >100k + neuro/resp symptoms) -> **leukapheresis** + hydroxyurea/TKI.
                - **Cancer-Associated VTE:** **Apixaban** preferred in GI malignancy (lower GI bleed risk than rivaroxaban/edoxaban) >=6 months while cancer active.
            """.trimIndent(),
            auditCorrectionNote = "Flagged legacy tumor lysis urine alkalinization — replaced with aggressive hydration + rasburicase/allopurinol."
        ),
        NotebookNoteEntity(
            id = "note_05_surgery_atls",
            notebookId = "05_Surgery",
            subjectTrackId = SubjectTrack.SURGERY.id,
            title = "ATLS 11th Ed. Trauma, Damage Control Resuscitation & Sigmoid Volvulus",
            speakerFaculty = "ATLS 11th Ed. / Paediatric Emergencies 2026 / INI-CET Mock",
            examFocus = "USMLE Step 3, ERMP 2027, NEET-PG",
            primaryTopics = "X-ABCDE, DCR 1:1:1, Massive hemothorax, Pelvic fracture urethral disruption, Hydatid PAIR, Sigmoid volvulus",
            auditFlag = "[VERIFIED AGAINST ATLS 11TH ED. & WSES]",
            confidenceTag = "HIGH",
            cleanedMarkdown = """
                ### ATLS 11th Edition & Damage Control
                - **X-ABCDE Priority:** Control exsanguinating external hemorrhage first (tourniquet/pelvic binder over greater trochanters), then Airway + C-spine stabilization, Breathing, Circulation, Disability, Exposure.
                - **Damage Control Resuscitation (DCR):** Permissive hypotension (except TBI where MAP/CPP must be protected), **1:1:1 RBC:FFP:platelets**, TXA within 3h, maintain ionized Ca2+ >1.0 mmol/L, avoid crystalloid overload.
                - **Massive Hemothorax:** **>=1500 mL immediate ICD output** (1700 mL) or **>=200 mL/h for 2-4h** -> **emergency thoracotomy**.
                - **Pelvic Fracture + Blood at Meatus + High-Riding Prostate:** Retrograde urethrogram (RUG) -> membranous disruption -> **suprapubic cystostomy (SPC)** now; delay urethroplasty.
                
                ### Tropical & GI Surgery (ERMP High-Yield)
                - **Sigmoid Volvulus:** Stable, no peritonitis -> **endoscopic decompression + flatus tube**. Gangrene/peritonitis -> emergency laparotomy + Hartmann resection.
                - **Hepatic Hydatid Cyst (Gharbi I-II, no biliary fistula):** Albendazole pre/post + **PAIR**.
            """.trimIndent(),
            auditCorrectionNote = "Clarified colorectal Tis (intramucosal carcinoma) = Stage 0, not T1a Stage I."
        ),
        NotebookNoteEntity(
            id = "note_06_peds_critical_care",
            notebookId = "06_Pediatrics",
            subjectTrackId = SubjectTrack.PEDIATRICS.id,
            title = "Pediatric Arrest Intubation, DKA pH Collapse, Post-ROSC, SCAMS & Bronchiolitis 2026",
            speakerFaculty = "Paediatric Emergencies 2025 & 2026 Conference + WHO/IMNCI",
            examFocus = "USMLE Step 3, ERMP 2027, Pediatric Critical Care",
            primaryTopics = "Cuffed ETT during CPR, DKA active hyperventilation, Post-ROSC 36-37.5C, Collapsed neonate PGE1, Bronchiolitis CPAP, SAM",
            auditFlag = "[UNVERIFIED CONFERENCE TRANSCRIPT — VERIFIED AGAINST AAP/WHO/ISPAD]",
            confidenceTag = "HIGH",
            cleanedMarkdown = """
                ### Resuscitation & DKA Intubation
                - **Pediatric Arrest Airway:** Hypoxic arrest etiology -> cuffed ETT protects against full-stomach regurgitation and allows continuous compressions. Do NOT pause compressions for checklists or wait for pulse checks. Lock VL view via physical hand contact on patient face; always preload a **stylet**.
                - **Intubating Pediatric DKA:** Never intubate for low GCS alone if Kussmaul breathing intact; intubate when **losing respiratory drive**. Give **3% HTS** + reduced ketamine (1 mg/kg) + rocuronium (1 mg/kg) with push-dose epi ready; **actively hyperventilate** during induction; match pre-intubation low PaCO2 (TV 10 mL/kg, RR ~30, PEEP 5). Avoid routine NaHCO3.
                - **Post-ROSC Bundle:** Normothermia **36.0-37.5°C** (THAPCA-OH), SpO2 **94-98%**, PaCO2 **4.5-6.0 kPa**, **levetiracetam 40 mg/kg** for masked seizures, treat hypoglycemia aggressively.
                
                ### Collapsed Neonate (SCAMS) & Bronchiolitis
                - **SCAMS:** Sepsis (cefotaxime+amoxicillin+acyclovir), Cardiac (**alprostadil PGE1** for duct-dependent shock/cyanosis; monitor apnea/hypotension), Abuse, Metabolic (**rapid serum ammonia** -> CVVH), Surgical. Resuscitate BEFORE intubation!
                - **Bronchiolitis 2026:** Maternal RSVpreF needs **>=14 days** before delivery. RR <30-40/min in <1m precedes **apnea**. Escalate failing HFNC (2 L/kg/min) at 1h directly to **CPAP** (3 L/kg/min adds discomfort without benefit).
                - **SAM (WHO/IMNCI):** BG <54 mg/dL + drowsy -> **5 mL/kg 10% dextrose IV** -> F-75. Vitamin A at 6-12m = **100,000 IU**; >1y/<8kg = 100,000 IU [CHECK].
            """.trimIndent(),
            auditCorrectionNote = "Corrected conference slang 'Prostin/dinoprostone' to IV alprostadil (PGE1) for neonatal ductal patency."
        ),
        NotebookNoteEntity(
            id = "note_07_obg_2025",
            notebookId = "07_Obstetrics_and_Gynecology",
            subjectTrackId = SubjectTrack.GYNOBS.id,
            title = "WHO 2025 PPH E-MOTIVE, MgSO4 Toxicity, PAS & Gyn Oncology",
            speakerFaculty = "ACOG / WHO 2025 PPH Guidelines / Ethiopian STG",
            examFocus = "USMLE Step 3, ERMP 2027, NEET-PG",
            primaryTopics = "WHO 2025 >=300 mL PPH trigger, MgSO4 Ca gluconate, Shoulder dystocia, Placenta accreta, Choriocarcinoma",
            auditFlag = "[VERIFIED AGAINST WHO 2025 PPH & ACOG GUIDELINES]",
            confidenceTag = "HIGH",
            cleanedMarkdown = """
                ### WHO 2025 PPH & Obstetric Emergencies
                - **WHO 2025 PPH Trigger:** Trigger the **5-in-1 E-MOTIVE bundle** (Early detection calibrated drape, Massage, Oxytocic drugs, Tranexamic acid 1 g IV <=3h, IV fluids, Examination/Escalation) at **>=300 mL blood loss with hemodynamic instability** (or >=500 mL regardless of vitals) — do not wait for 500 mL if tachycardic/hypotensive.
                - **MgSO4 Toxicity:** Absent DTRs -> respiratory depression (<12-16/min) -> oliguria (<100 mL/4h). Stop MgSO4 + give **IV calcium gluconate 1 g (10 mL of 10%)** over 3-10 min.
                - **Shoulder Dystocia:** McRoberts -> suprapubic pressure -> rotational / posterior arm delivery (NEVER fundal pressure).
                - **Placenta Accreta Spectrum (PAS):** Prior CS + placenta previa + loss of retroplacental clear zone + placental lacunae -> scheduled **CS hysterectomy at 34-37 weeks** leaving placenta in situ.
                
                ### Gynecology & Oncology
                - **Granulosa Cell Tumor:** Coffee-bean nuclei, Call-Exner bodies, PMB -> marker **inhibin**.
                - **Post-Molar GTN (FIGO Stage III low-risk):** Lung mets + beta-hCG 25,000 -> **single-agent methotrexate**.
            """.trimIndent(),
            auditCorrectionNote = "Updated routine AMTSL note: methylergometrine/Syntometrine dropped from routine AMTSL prevention in favor of oxytocin/heat-stable carbetocin."
        ),
        NotebookNoteEntity(
            id = "note_08_pharma_novel",
            notebookId = "08_Pharmacology",
            subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
            title = "FDA 2024-2026 Novel Drugs, Digoxin PK, CYP2C19 & Antifungal Resistance",
            speakerFaculty = "FDA Approvals / Katzung / INI-CET Mock Audit",
            examFocus = "USMLE Step 3, INI-CET, NEET-PG, ERMP 2027",
            primaryTopics = "Suzetrigine NaV1.8, Resmetirom THR-beta, Nirsevimab YTE, Mavacamten, Digoxin Digibind, Clopidogrel CYP2C19",
            auditFlag = "[VERIFIED AGAINST FDA LABELS & KATZUNG]",
            confidenceTag = "HIGH",
            cleanedMarkdown = """
                ### Novel Pharmacology (2024-2026)
                - **Suzetrigine (VX-548):** Selective **NaV1.8 voltage-gated sodium channel inhibitor** on peripheral DRG nociceptors for moderate-to-severe acute pain; no CNS addiction or QTc prolongation; avoid strong CYP3A inhibitors.
                - **Resmetirom:** Selective/partial **THR-beta agonist** reducing hepatic fat/fibrosis in non-cirrhotic F2-F3 MASH.
                - **Nirsevimab:** Long-acting anti-RSV F-protein mAb using **YTE triple Fc mutation** for ~5-month coverage.
                - **Mavacamten:** Cardiac myosin inhibitor for symptomatic obstructive HCM (monitor LVEF).
                - **Zuranolone / Brexanolone:** GABA-A positive allosteric modulators for postpartum depression (oral 14d vs IV).
                
                ### Classic High-Yield Pharmacology
                - **Digoxin:** High Vd (6-7 L/kg) -> hemodialysis useless -> **Digibind**. Toxicity causes **hyperkalemia** + **PAT with AV block**; hypokalemia precipitates toxicity.
                - **Clopidogrel:** Prodrug needing **CYP2C19**; in *2/*2 LOF switch to **ticagrelor** or **prasugrel** (avoid omeprazole; pantoprazole safe locally in Ethiopia).
                - **Antifungal Resistance:** Echinocandins = *FKS1/FKS2*; Azoles = *ERG11*; Flucytosine = rapid monotherapy resistance.
            """.trimIndent(),
            auditCorrectionNote = "Corrected ASR transcript garbles ('cholesterime' -> nirsevimab, 'susetriine' -> suzetrigine, 'adeconumab tau' -> amyloid-beta)."
        ),
        NotebookNoteEntity(
            id = "note_09_path_micro_gn",
            notebookId = "09_Pathology_and_Microbiology",
            subjectTrackId = SubjectTrack.MISCELLANEOUS.id,
            title = "Glomerulonephritis IF/EM Matrix, Acid-Fast %, VRE/NDM-1 & NACO 2024",
            speakerFaculty = "Dr. Sparsh Gupta / Robbins / Sastry / NACO 2024",
            examFocus = "USMLE Step 2 CK / 3, NEET-PG, INI-CET, ERMP 2027",
            primaryTopics = "PSGN vs IgAN vs RPGN vs Alport, ZN H2SO4 %, VanA, NDM-1, Aspergillus vs Talaromyces",
            auditFlag = "[VERIFIED AGAINST ROBBINS, SASTRY & KDIGO]",
            confidenceTag = "HIGH",
            cleanedMarkdown = """
                ### Glomerulonephritis (File 030)
                - **Nephritic vs Urologic Hematuria:** Glomerular RBCs bind Tamm-Horsfall protein forming **RBC casts** + **dysmorphic RBCs** (stones/CA -> isomorphic RBCs).
                - **PSGN:** Child 2-3w post-strep, low C3, **starry-sky** granular IgG/C3 IF, **subepithelial humps** on EM.
                - **IgA Nephropathy:** Adult 2-3d synpharyngitic hematuria, normal C3, **mesangial IgA**.
                - **RPGN (Crescents + GBM breaks):** Type 1 Goodpasture (**alpha-3 type IV collagen**, linear IgG IF); Type 2 Immune complex; Type 3 Pauci-immune ANCA.
                - **Alport Syndrome:** X-linked **alpha-5 type IV collagen** (GN + SNHL + anterior lenticonus) -> **basket-weave GBM** on EM, negative IF.
                
                ### Microbiology & STI Kits
                - **Acid-Fast H2SO4:** *M. tuberculosis* 25%, *M. leprae* 5%, *Nocardia* 1%.
                - **VanA VRE:** D-Ala-D-Ala -> D-Ala-D-Lactate. **NDM-1 CRE:** *E. coli, Klebsiella, Pseudomonas, Acinetobacter, Citrobacter*.
                - **NACO 2024 Kit 8 (Brown):** Anorectal discharge -> cefixime 800 mg STAT + doxycycline 100 mg BID x 7d [CHECK].
            """.trimIndent(),
            auditCorrectionNote = "Verified Alport alpha-5 vs Goodpasture alpha-3 type IV collagen targets and starry-sky differential (PSGN IF vs Burkitt LN vs NCC CT)."
        ),
        NotebookNoteEntity(
            id = "note_10_radio_anesth",
            notebookId = "10_Radiology_and_Anesthesia",
            subjectTrackId = SubjectTrack.MISCELLANEOUS.id,
            title = "Gadolinium NSF, Amsorb, Dibucaine, CJD MRI & Mammography Radiation Audit",
            speakerFaculty = "ACR Contrast Manual / ASRA / INI-CET Mock Audit",
            examFocus = "USMLE Step 3, INI-CET, NEET-PG",
            primaryTopics = "NSF eGFR <30 Class I vs II, Amsorb, Dibucaine <20, CJD DWI, VQ scan PE, Mammography dose",
            auditFlag = "[AUDITED — CORRECTED MAMMOGRAPHY DOSE & PANDA SIGN]",
            confidenceTag = "HIGH",
            cleanedMarkdown = """
                ### Radiology Safety & Signs
                - **NSF Risk (ACR):** **CKD Stage 4-5 (eGFR <30)** with Group I **linear** gadolinium agents; Group II macrocyclic agents (gadoterate, gadobutrol) carry minimal/near-zero NSF risk.
                - **Neuro MRI:** CJD = DWI/ADC **pulvinar/hockey-stick + cortical ribbon** signs. **Face of giant panda** = **Wilson's disease** (copper); **Eye-of-the-tiger** = **PKAN** (iron).
                - **2-View Mammography Dose:** **~0.4 mSv** (0.2-0.8 mSv) — NOT 22 mSv [AUDIT FIX].
                
                ### Anesthesia
                - **Amsorb:** Ca(OH)2 + CaCl2 + CaSO4 (NO NaOH/KOH -> avoids Compound A with sevoflurane and CO with desflurane).
                - **Dibucaine Number <20:** Prolonged succinylcholine paralysis = atypical/deficient **pseudocholinesterase** (>80 normal).
                - **Airway Generations:** Ambu Aura40 = 1st-gen LMA; Ambu AuraGain = 2nd-gen (gastric drain channel) [AUDIT FIX].
            """.trimIndent(),
            auditCorrectionNote = "Fixed 3 transcript errors: Face of giant panda = Wilson's (not PKAN); Ambu Aura40 = 1st-gen; Mammography = ~0.4 mSv."
        ),
        NotebookNoteEntity(
            id = "note_11_ortho_ent_ophtho",
            notebookId = "11_Ortho_ENT_Ophthalmology",
            subjectTrackId = SubjectTrack.OPHTHALMOLOGY.id,
            title = "Elbow Trauma (Gartland/Terrible Triad/Essex-Lopresti), Parapharyngeal Abscess & Buphthalmos",
            speakerFaculty = "Dr. Sachin + AAOS / AAO / AAO-HNS",
            examFocus = "USMLE Step 3, ERMP 2027, NEET-PG, FMGE",
            primaryTopics = "CRITOE, Pink pulseless supracondylar, Terrible Triad, Essex-Lopresti, Charcot Eichenholtz, Ludwig/Parapharyngeal, Congenital glaucoma",
            auditFlag = "[VERIFIED AGAINST AAOS, AAO & AAO-HNS]",
            confidenceTag = "HIGH",
            cleanedMarkdown = """
                ### Orthopedics — Elbow & Trauma (File 031)
                - **CRITOE (Years):** Capitellum 2, Radial head 4, Internal epicondyle 6, Trochlea 8, Olecranon 9-10, External epicondyle 12.
                - **Supracondylar Fracture:** 3 bony points **maintained**; extension 97% -> **AIN** palsy ('OK' sign lost). Pink pulseless hand -> **immediate closed reduction + lateral K-wire pinning**, explore brachial artery ONLY if cold/ischemic post-reduction. Volkmann ischemia = deep FPL/FDP -> fasciotomy <=2h. Cubitus varus -> French lateral closing-wedge osteotomy.
                - **Lateral Condyle (Milch I/II):** Always ORIF displaced fractures -> late cubitus valgus -> **tardy ulnar nerve palsy** (osteotomy + anterior transposition).
                - **Dislocations & Forearm:** **Terrible Triad** = posterior elbow dislocation + radial head # + coronoid #. **Essex-Lopresti** = radial head # + interosseous membrane tear + DRUJ disruption (never excise radial head alone). Pulled elbow (<5y) -> supination + hyperflexion.
                - **Proximal Radioulnar Synostosis:** 4-type classification = **Cleary & Omer** (not O'Rahilly) [AUDIT FIX].
                
                ### ENT & Ophthalmology
                - **Parapharyngeal Abscess:** Prominent trismus + medial displacement of tonsil & posterior pillar + **external neck swelling** (airway emergency). Base of tongue CA referred otalgia = **CN IX (Jacobson)**.
                - **Congenital Glaucoma (Buphthalmos):** Cornea >11.5 mm at birth, **Haab striae** (horizontal Descemet tears), **brimonidine strictly contraindicated** (infant apnea/CNS depression).
            """.trimIndent(),
            auditCorrectionNote = "Corrected congenital radioulnar synostosis classification attribution to Cleary & Omer."
        ),
        NotebookNoteEntity(
            id = "note_12_derm_psych_ethics",
            notebookId = "12_Dermatology_and_Psychiatry",
            subjectTrackId = SubjectTrack.ETHICS.id,
            title = "2025 Ethiopian Ethics Proclamation, Cotard/Capacity, PRP, Alopecia Areata & Leprosy",
            speakerFaculty = "2025 Ethiopian Health Ethics Proclamation / DSM-5-TR / AAD / WHO",
            examFocus = "ERMP 2027, USMLE Step 3, NEET-PG",
            primaryTopics = "Passive euthanasia 3-professional rule, Cotard syndrome capacity, PRP, Bullous pemphigoid, OCD SSRI dose curve",
            auditFlag = "[VERIFIED AGAINST 2025 ETHIOPIAN ETHICS PROCLAMATION & DSM-5-TR]",
            confidenceTag = "HIGH",
            cleanedMarkdown = """
                ### Localized Medical Ethics (ERMP 2027 & USMLE Step 3)
                - **2025 Ethiopian Health Ethics Proclamation — Passive Euthanasia:** Withholding or withdrawing futile life-sustaining treatment (passive euthanasia) is permissible ONLY upon documented **agreement of three (3) qualified medical professionals** confirming terminal/irreversible futility, paired with valid patient advance directive or authorized surrogate consent. Active euthanasia remains strictly prohibited.
                - **Decision-Making Capacity (CURES):** Communicate a choice, Understand information, Reason through alternatives, Appreciate personal consequences, free of psychotic delusion overriding reality (e.g., **Cotard syndrome** refusing fluids believing body is dead = **lacks capacity**).
                
                ### Psychiatry & Dermatology
                - **OCD Pharmacotherapy:** High-dose SSRIs (positive dose-response curve); clomipramine second-line.
                - **Bullous Pemphigoid:** Tense bullae, **Nikolsky negative**, subepidermal eosinophils, linear IgG/C3 at BMZ.
                - **PRP:** Cephalocaudal orange-red plaques + **islands of sparing** + waxy palmoplantar keratoderma.
                - **WHO Leprosy MDT:** PB (6 months) vs MB (12 months); Type 1/2 reactions -> **continue MDT** + prednisolone (add clofazimine/thalidomide for severe ENL).
            """.trimIndent(),
            auditCorrectionNote = "Integrated 2025 Ethiopian Health Ethics Proclamation 3-professional rule alongside DSM-5-TR capacity standards."
        ),
        NotebookNoteEntity(
            id = "note_13_psm_tox_basic",
            notebookId = "13_PSM_Forensic_and_Basic_Sciences",
            subjectTrackId = SubjectTrack.MISCELLANEOUS.id,
            title = "Toxicology Hyper-Revision, Anatomy High-Yield, Biochemistry IEMs & Biostats",
            speakerFaculty = "Dr. Atul Gupta, Dr. DK, Dr. Ankur Jain + USPSTF / WHO",
            examFocus = "USMLE Step 3, ERMP 2027, NEET-PG, INI-CET, FMGE",
            primaryTopics = "Methanol/EG/OP/Cyanide/Metals/Snakes, Pterion/CNs/Perineum/Brachial, GSD/ETC/Urea Cycle, Funnel plot/NPV/MITTS",
            auditFlag = "[AUDITED — TOXICOLOGY, ANATOMY & BIOCHEMISTRY MERGED]",
            confidenceTag = "HIGH",
            cleanedMarkdown = """
                ### Clinical Toxicology (File 027 — Audited)
                - **Methanol vs. Ethylene Glycol:** Both treated with **fomepizole** (competitive ADH inhibitor; ethanol if unavailable) + hemodialysis if severe. Methanol = formic acid + ocular toxicity + **folic acid**; EG = oxalic acid + hypocalcemia + envelope crystals + **B1/B6/Ca gluconate**.
                - **Corrosives & Lavage:** Alkalis (liquefactive esophageal) > acids (coagulative stomach). Lavage CI in corrosives EXCEPT **carbolic acid** (hardens stomach). **HF** = inorganic acid causing liquefactive necrosis + hypocalcemia (Ca gluconate).
                - **OP vs Carbamates:** OP = Atropine -> Pralidoxime -> Diazepam; **NO pralidoxime in carbamates**.
                - **Heavy Metals:** Acute As = throat pain -> bloody -> rice-water stool; Lead (ABCDEF) = ALAD/ferrochelatase inhibition, basophilic stippling, wrist drop (**BAL first -> CaNa2EDTA**); BAL CIs = **SeICo** (Se, Fe, Cd, organic Hg).
                - **Snakes & Cyanide:** Viper = 20-min WBCT; Elapid = neurotoxic (cobra -> neostigmine+atropine). Cyanide = **hydroxocobalamin** (best) or Eli Lilly kit.
                
                ### Anatomy (File 028) & Biochemistry (File 023)
                - **Pterion (Fast GPS):** Overlies anterior division **MMA** (EDH). **CN III/IV exception:** SR & SO nuclei are **contralateral**. **Spiral of Tillaux:** MR 5.5, IR 6.5, LR 6.9, SR 7.7 mm. **Superficial perineal pouch** (open sac, Holden's line) vs **Deep** (closed sac).
                - **ETC & Uncouplers:** I (rotenone, 4H+), II (malonate, 0H+), III (antimycin/BAL, 4H+), IV (CO/CN-/H2S/azide, 2H+), V (oligomycin F0). Uncouplers = 2,4-DNP, thermogenin, T4, unconjugated bilirubin.
                - **Urea Cycle:** **OTC deficiency** = low citrulline + **orotic aciduria**; CPS1 = normal orotic acid (obligate activator **NAG**).
                - **Biostats & Mass Casualty:** Funnel plot = publication bias. MITTS: walking = P3, catastrophic bleed/abnormal vitals = P1, >=12y pulseless = dead.
            """.trimIndent(),
            auditCorrectionNote = "Resolved File 027 fomepizole antecedent phrasing, Eli Lilly/deferoxamine spellings, and carbamate/OP charcoal nuances."
        )
    )
}
