package com.example.data.local

import com.example.data.model.AnkiCardTrack
import com.example.data.model.SubjectTrack

object SeedVignetteAndAnkiData {

    val seedVignettes: List<VignetteEntity> = listOf(
        // 1. SURGERY
        VignetteEntity(
            id = "vig_surg_01",
            subjectTrackId = SubjectTrack.SURGERY.id,
            examTracksCsv = "USMLE Step 3,ERMP 2027,NEET-PG",
            confidenceTag = "HIGH",
            title = "ATLS 11th Ed. Blunt Chest Trauma & Massive Hemothorax",
            clinicalVignette = "A 34-year-old man is brought to the trauma bay 20 minutes after a high-speed motorcycle collision. On primary survey, his airway is patent, RR is 30/min, SpO2 88% on non-rebreather, HR 132/min, and BP 78/48 mmHg. Breath sounds are absent on the right with dullness to percussion, and neck veins are flat. After initiating balanced 1:1:1 massive transfusion and placing a right 32-Fr tube thoracostomy, 1,700 mL of dark blood drains immediately, followed by 260 mL/h over the next 2 hours while BP remains 82/50 mmHg. Which is the MOST APPROPRIATE next step in management?",
            optionA = "Clamp the chest tube intermittently to create tamponade and obtain an urgent CT angiogram of the chest.",
            optionB = "Proceed immediately to emergency right anterolateral/posterolateral thoracotomy in the operating room.",
            optionC = "Administer 3 L of lactated Ringer's solution rapidly to normalize systolic BP to 120 mmHg.",
            optionD = "Insert a second right chest tube posteriorly and observe for another 4 hours.",
            optionE = "Perform urgent bedside pericardiocentesis followed by diagnostic peritoneal lavage.",
            correctOption = "B",
            phase1ProbeHint = "Check the dual ATLS 11th Edition thresholds for massive hemothorax: initial immediate chest tube output (>=1,500 mL) and ongoing hourly blood loss (>=200 mL/h for 2-4h) in a non-responder.",
            phase2DeductiveChain = "1) Hypotension + flat neck veins + absent breath sounds + dullness to percussion = hemorrhagic shock from right massive hemothorax (NOT tension pneumothorax, which shows hyperresonance + distended neck veins). 2) Initial ICD output of 1,700 mL (>=1,500 mL) PLUS ongoing output >200 mL/h (260 mL/h x 2h) with persistent instability meets ATLS 11th Ed. criteria for surgical hemorrhage control -> emergency thoracotomy.",
            phase3DistractorAudit = "A||Clamping the chest tube does NOT tamponade pleural arterial bleeding and converts hemothorax into tension physiology; CTA delays life-saving thoracotomy in an unstable patient.;;" +
                "B||Correct: Immediate thoracotomy is mandatory for >=1,500 mL initial blood or >=200 mL/h x 2-4h with hemodynamic instability.;;" +
                "C||Aggressive crystalloid resuscitation to normotension dilutes clotting factors, pops early clots, and worsens coagulopathy (ATLS 11th DCR favors 1:1:1 blood products and TXA <=3h).;;" +
                "D||Ongoing output 260 mL/h with BP 82/50 already crosses the operative threshold; watching 4 more hours risks exsanguinating arrest.;;" +
                "E||Flat neck veins and unilateral dullness exclude cardiac tamponade; intra-thoracic massive bleed is the clear shock source.",
            phase4RevisionRows = "Initial ICD Output Trigger||>=1,500 mL immediate blood||Same in Ethiopian STG & ATLS 11th Ed.;;" +
                "Ongoing Hourly Trigger||>=200 mL/h for 2-4 hours||Plus persistent hemodynamic instability;;" +
                "Resuscitation Strategy||1:1:1 RBC:FFP:Platelets + TXA <=3h||Permissive hypotension until bleeding controlled",
            ethiopianVsInternational = "ATLS 11th Ed. & Ethiopian surgical protocols align on >=1,500 mL initial or >=200 mL/h ongoing bleeding as thoracotomy triggers. Where 1:1:1 component therapy is scarce locally, warm fresh whole blood + TXA 1 g IV <=3h is used.",
            phase5SynapseLink = "Connect massive hemothorax (>=1,500 mL) -> pulmonary/intercostal/internal mammary arterial laceration vs. blunt aortic injury (widened mediastinum -> CT angio ONLY if hemodynamically stable).",
            similarConceptFollowup = "If the same trauma patient instead had a soft, non-peritonitic abdomen, stable vitals, and an 80-year-old history of constipation with a 'coffee-bean' loop on AXR, what is the next step? -> Endoscopic decompression + flatus tube (sigmoid volvulus)."
        ),

        // 2. GYNOBS
        VignetteEntity(
            id = "vig_obg_01",
            subjectTrackId = SubjectTrack.GYNOBS.id,
            examTracksCsv = "USMLE Step 3,ERMP 2027,NEET-PG",
            confidenceTag = "HIGH",
            title = "WHO 2025 PPH E-MOTIVE Bundle & MgSO4 Toxicity Management",
            clinicalVignette = "A 31-year-old G2P2 woman with severe preeclampsia receives a 4-g IV loading dose of magnesium sulfate followed by 2 g/h infusion during labor. She delivers vaginally over an intact perineum, and 15 minutes later a calibrated blood-collection drape measures 350 mL of brisk vaginal bleeding. Simultaneously, her HR rises to 122/min, BP drops to 88/54 mmHg, her respiratory rate falls to 9/min, deep tendon reflexes are absent, and 4-hour urine output is 35 mL. Which is the MOST APPROPRIATE immediate dual intervention?",
            optionA = "Wait until blood loss reaches 500 mL before starting uterotonics, and decrease MgSO4 to 1 g/h.",
            optionB = "Stop MgSO4 immediately, administer IV calcium gluconate 1 g (10% 10 mL) over 3-10 min, and simultaneously trigger the WHO 2025 E-MOTIVE PPH bundle (uterine massage, oxytocin, TXA 1 g IV, IV fluids).",
            optionC = "Administer methylergometrine 0.2 mg IM as routine prophylaxis and draw a stat serum magnesium level before interrupting the infusion.",
            optionD = "Perform immediate manual uterine exploration under spinal anesthesia while continuing MgSO4.",
            optionE = "Administer IV labetalol 20 mg and wait 30 minutes to repeat vital signs.",
            correctOption = "B",
            phase1ProbeHint = "Identify TWO simultaneous life-threatening emergencies: (1) Preeclampsia-oliguria respiratory arrest, and (2) the NEW WHO 2025 blood-loss threshold when hemodynamic instability is present.",
            phase2DeductiveChain = "1) Absent DTRs + RR 9/min + oliguria (<100 mL/4h) = acute MgSO4 neuromuscular/respiratory toxicity -> stop MgSO4 + IV calcium gluconate 1 g immediately. 2) Per WHO 2025 PPH Consolidated Guidelines, >=300 mL blood loss WITH abnormal hemodynamic signs (HR 122, BP 88/54) triggers immediate PPH management via the 5-in-1 E-MOTIVE bundle (massage, oxytocic, TXA 1 g IV <=3h, IV fluids, exam/escalation) rather than waiting for 500 mL.",
            phase3DistractorAudit = "A||Waiting for 500 mL violates WHO 2025 PPH guidelines when vitals are unstable (>=300 mL trigger); reducing MgSO4 does not reverse respiratory arrest.;;" +
                "B||Correct: Immediate MgSO4 cessation + calcium gluconate reverses neuromuscular paralysis while E-MOTIVE arrests early hemorrhagic shock.;;" +
                "C||Waiting for a serum Mg level causes lethal delay; additionally, methylergometrine is contraindicated in preeclampsia/hypertension and dropped from routine AMTSL prevention.;;" +
                "D||Spinal anesthesia in active shock + ongoing MgSO4 worsens maternal hypotension and respiratory arrest.;;" +
                "E||Labetalol in a hypotensive bleeding patient (BP 88/54) precipitates cardiovascular collapse.",
            phase4RevisionRows = "WHO 2025 PPH Trigger||>=300 mL + unstable vitals (or >=500 mL)||Calibrated drape + E-MOTIVE 5-in-1 bundle;;" +
                "MgSO4 Toxicity Threshold||Absent DTRs -> RR <12-16/min -> Oliguria||Stop MgSO4 + IV Ca gluconate 1 g (10 mL of 10%);;" +
                "Preeclampsia Uterotonic||Oxytocin / Heat-stable carbetocin + TXA 1 g||Avoid ergometrine (causes severe HTN/stroke)",
            ethiopianVsInternational = "WHO 2025 E-MOTIVE bundle and Ethiopian STG both prioritize calibrated blood loss estimation, oxytocin + TXA 1 g IV <=3h, and clinical MgSO4 monitoring (DTRs, RR, UO) with immediate IV calcium gluconate 1 g rescue.",
            phase5SynapseLink = "Connect oliguria (<30 mL/h) -> impaired renal clearance of Mg2+ -> neuromuscular blockade (reversible by Ca2+ competing at presynaptic/postsynaptic junctions).",
            similarConceptFollowup = "If bleeding persists despite E-MOTIVE and bimanual compression in a low-resource Ethiopian health center, what temporizing mechanical device is recommended next? -> Uterine balloon tamponade (condom-catheter / Bakri balloon) + non-pneumatic anti-shock garment (NASG) during transfer."
        ),

        // 3. PEDIATRICS
        VignetteEntity(
            id = "vig_peds_01",
            subjectTrackId = SubjectTrack.PEDIATRICS.id,
            examTracksCsv = "USMLE Step 3,ERMP 2027,NEET-PG",
            confidenceTag = "HIGH",
            title = "Intubating Pediatric DKA with Cerebral Edema & Loss of Kussmaul Drive",
            clinicalVignette = "A 5-year-old boy with severe DKA (pH 6.90, PaCO2 1.5 kPa [11 mmHg], base excess -27 mmol/L) and CT-confirmed cerebral edema deteriorates neurologically in the ED. His respiratory rate drops abruptly from 48/min to 22/min, GCS falls to 5, and he requires a jaw thrust. BP is 90/60 mmHg, HR 140/min, SpO2 97% on O2. What is the MOST APPROPRIATE airway and ventilation strategy?",
            optionA = "Perform classic apneic RSI with propofol + succinylcholine, then ventilate to a normal PaCO2 of 5.0 kPa.",
            optionB = "Give 3% hypertonic saline pre-induction, induce with reduced ketamine (1 mg/kg) + rocuronium (1 mg/kg) with push-dose epi ready while actively hyperventilating, then ventilate at TV 10 mL/kg, RR ~30/min, PEEP 5 matching pre-intubation PaCO2 (~1.5 kPa).",
            optionC = "Give IV sodium bicarbonate 2 mEq/kg, insert a pre-intubation NG tube, and await femoral central venous line placement.",
            optionD = "Withhold intubation and repeat IV mannitol while applying cricoid pressure.",
            optionE = "Induce with midazolam + fentanyl and set ventilator RR 52/min with PEEP 10 cmH2O.",
            correctOption = "B",
            phase1ProbeHint = "Calculate what happens to pH (base excess -27) during 60 seconds of apneic RSI or if the ventilator targets a 'normal' PaCO2 of 5.0 kPa.",
            phase2DeductiveChain = "1) Intubate DKA ONLY when losing Kussmaul drive (RR 48 -> 22/min). 2) Classic apneic RSI raises PaCO2 ~1.6 kPa in 1 min, collapsing pH from 6.90 to ~6.75 -> cardiac arrest. 3) Pre-treat with 3% HTS (restores preload + lowers ICP), use reduced ketamine + rocuronium with push-dose epi, actively hyperventilate during induction, and match low pre-intubation PaCO2 initially (high TV 10 mL/kg, moderate RR, low PEEP 5).",
            phase3DistractorAudit = "A||Apneic RSI + normalizing PaCO2 to 5.0 kPa causes fatal hypercapnic acidemia and cerebral vasodilation/coning; propofol drops preload.;;" +
                "B||Correct: Prevents apneic pH collapse, protects cerebral perfusion pressure, and avoids breath-stacking.;;" +
                "C||Routine pre-intubation NaHCO3 worsens cerebral edema; pre-intubation NG triggers vomiting/ICP spikes; CVL delays airway and carries ~40% DVT risk in DKA.;;" +
                "D||Losing respiratory drive with GCS 5 requires immediate airway security; cricoid pressure distorts pediatric airways.;;" +
                "E||Midazolam/fentanyl risk shock; RR 52/min causes severe breath-stacking and impaired cerebral venous return.",
            phase4RevisionRows = "Intubation Trigger in DKA||Loss of respiratory drive / hypoventilation||Do NOT intubate for low GCS alone if Kussmaul intact;;" +
                "Induction & Osmotherapy||3% HTS + reduced ketamine 1 mg/kg + rocuronium||Push-dose epinephrine ready; avoid propofol;;" +
                "Initial Ventilator Target||Match pre-intubation PaCO2 (~1.5 kPa)||TV 10 mL/kg, moderate RR, low PEEP 5",
            ethiopianVsInternational = "ISPAD / Pediatric Emergencies 2026 and Ethiopian pediatric critical care both emphasize avoiding NaHCO3 and preventing peri-intubation hypercapnia. Where 3% HTS is unavailable locally, IV mannitol 0.5-1 g/kg + careful BVM hyperventilation matching Kussmaul rate bridges to definitive care.",
            phase5SynapseLink = "Connect Winter's formula / Kussmaul compensation -> metabolic buffer exhaustion -> abrupt PaCO2 rise during apnea causing lethal intracellular myocardial acidosis.",
            similarConceptFollowup = "In contrast, a 10-day-old neonate presents in shock with absent femoral pulses and lactate 11 mmol/L. Should you intubate immediately before fluid/vasoactive resuscitation? -> No (C-ABC): resuscitate with fluids, peripheral epinephrine, and IV alprostadil (PGE1) BEFORE reduced-ketamine intubation."
        ),

        // 4. ETHICS (LOCALIZED)
        VignetteEntity(
            id = "vig_eth_01",
            subjectTrackId = SubjectTrack.ETHICS.id,
            examTracksCsv = "ERMP 2027,USMLE Step 3",
            confidenceTag = "CHECK",
            title = "Ethiopian Legal Reference — End-of-Life Care & Withdrawal of Support",
            clinicalVignette = "A 74-year-old man in an Ethiopian tertiary ICU has irreversible multiorgan failure and massive brainstem hemorrhage with absent brainstem reflexes (short of formal brain death criteria) after 18 days on mechanical ventilation. Years earlier, he executed a clear advance directive refusing prolonged mechanical life support in terminal states, and his wife and adult children ask the treating internist to withdraw ventilator support. Ethiopian legal reference: verify the current law and any implementing directive before relying on this point. Do not apply a general 3-professional rule to withdrawal of care.",
            optionA = "The sole attending physician may withdraw the ventilator immediately based on family request alone.",
            optionB = "Documented agreement of at least three (3) qualified medical professionals confirming terminal futility, aligned with the patient's valid directive/surrogate authorization.",
            optionC = "Administer a lethal bolus of potassium chloride (active euthanasia) if two physicians agree.",
            optionD = "Refuse withdrawal unconditionally because passive withholding/withdrawal of futile care is illegal under all circumstances.",
            optionE = "Obtain a criminal court order from the Federal High Court before palliative analgesia can be provided.",
            correctOption = "B",
            phase1ProbeHint = "Ethiopian legal reference: verify the current law and any implementing directive before relying on this point. Do not apply a general 3-professional rule to withdrawal of care.",
            phase2DeductiveChain = "Ethiopian legal reference: verify the current law and any implementing directive before relying on this point. Do not apply a general 3-professional rule to withdrawal of care.",
            phase3DistractorAudit = "A||Ethiopian legal reference: verify the current law and any implementing directive before relying on this point. Do not apply a general 3-professional rule to withdrawal of care.;;" +
                "B||FLAGGED [CHECK]: Answer key retained pending owner review. Ethiopian legal reference: verify the current law and any implementing directive before relying on this point. Do not apply a general 3-professional rule to withdrawal of care.;;" +
                "C||Active euthanasia (administering a lethal agent to intentionally cause death) is widely prohibited; verify applicable local law.;;" +
                "D||Verify applicable local law and institutional ethics guidance regarding withholding/withdrawing non-beneficial care.;;" +
                "E||Verify applicable local legal procedures; do not delay palliative symptom care without confirming requirements.",
            phase4RevisionRows = "Ethiopian Legal Reference||Verify current law and any implementing directive||Do not apply a general 3-professional rule to withdrawal of care;;" +
                "USMLE Step 3 Standard||Living will > Durable POA > Next-of-kin hierarchy||Attending + ethics consultation if conflict;;" +
                "Active Euthanasia||Prohibited in USMLE ethics||Palliative analgesia (double effect) is permitted",
            ethiopianVsInternational = "Ethiopian legal reference: verify the current law and any implementing directive before relying on this point. Do not apply a general 3-professional rule to withdrawal of care. On USMLE Step 3, surrogate hierarchy (Patient directive -> Healthcare proxy -> Spouse -> Adult children -> Parents) governs withdrawal without a fixed 3-physician statutory count.",
            phase5SynapseLink = "Connect passive withdrawal of futile care -> doctrine of double effect (providing opioids/benzodiazepines for dyspnea relief even if respiration slows is ethical because intent is symptom relief).",
            similarConceptFollowup = "A competent 45-year-old Jehovah's Witness refuses a life-saving RBC transfusion after a GI bleed. Ethiopian legal reference: verify the current law and any implementing directive before relying on this point. Do not apply a general 3-professional rule to withdrawal of care."
        ),

        // 5. PSYCHIATRY
        VignetteEntity(
            id = "vig_psych_01",
            subjectTrackId = SubjectTrack.PSYCHIATRY.id,
            examTracksCsv = "USMLE Step 3,ERMP 2027,NEET-PG",
            confidenceTag = "HIGH",
            title = "Cotard Syndrome, Capacity Assessment & Neuroleptic Malignant Syndrome",
            clinicalVignette = "A 66-year-old woman with 4 months of severe anhedonia, weight loss, and insomnia stops drinking water for 3 days. On exam she is orthostatic with dry mucous membranes and calmly states, 'There is no reason to give me IV fluids because my stomach has rotted away and I have been dead since Tuesday.' Metabolic panel shows Na+ 149 mEq/L and BUN 38 mg/dL. She refuses IV hydration. Which is the MOST APPROPRIATE next step in management?",
            optionA = "Respect her refusal because she is calm, alert, and oriented to person and place.",
            optionB = "Determine she lacks decision-making capacity due to nihilistic delusions (Cotard syndrome), initiate medically necessary IV hydration, and treat urgently with ECT or combination antidepressant plus antipsychotic.",
            optionC = "Diagnose Capgras syndrome and discharge her with outpatient fluoxetine monotherapy.",
            optionD = "Diagnose Ganser syndrome and confront her with a normal abdominal ultrasound to disprove her belief.",
            optionE = "Administer high-dose IV haloperidol 20 mg immediately as monotherapy without medical stabilization.",
            correctOption = "B",
            phase1ProbeHint = "Identify the specific named delusional syndrome ('organs rotted away / already dead') and test whether she meets the 'Appreciation' criterion of decision-making capacity.",
            phase2DeductiveChain = "1) Severe depression + nihilistic delusions (believing organs are missing/dead) = **Cotard syndrome** (psychotic depression). 2) Because her fixed delusion directly drives refusal of life-saving hydration, she lacks capacity (fails Appreciation & Reasoning). 3) Immediate medical stabilization (IV fluids) + urgent **ECT** (gold standard for psychotic depression with refusal of intake) or **antidepressant + atypical antipsychotic** is required.",
            phase3DistractorAudit = "A||Being calm or oriented does not establish capacity when a nihilistic delusion impairs appreciation of medical consequences.;;" +
                "B||Correct: Addresses capacity, dehydration, and definitive treatment of psychotic depression (ECT or combo pharmacotherapy).;;" +
                "C||Capgras is the imposter delusion; SSRI monotherapy and outpatient discharge are inadequate and unsafe.;;" +
                "D||Ganser syndrome involves approximate answers (vorbeireden); arguing against delusions does not restore capacity.;;" +
                "E||High-dose IV haloperidol without fluid/electrolyte correction risks torsades/NMS and ignores depressive psychosis.",
            phase4RevisionRows = "Cotard vs Capgras vs Fregoli||Cotard=dead/no organs; Capgras=imposter; Fregoli=disguised||All can impair capacity if driving care refusal;;" +
                "Psychotic Depression Rx||ECT (rapid) or SSRI/SNRI + Antipsychotic||SSRI monotherapy has low efficacy;;" +
                "NMS vs Serotonin Syndrome||NMS: lead-pipe rigidity, slow onset, high CK -> Dantrolene||SS: clonus/hyperreflexia, rapid onset -> Cyproheptadine",
            ethiopianVsInternational = "APA guidelines favor ECT first-line when psychotic depression threatens starvation/dehydration. In Ethiopian regional hospitals without immediate ECT, admit under psychiatric/medical joint care, hydrate IV/NG, and start fluoxetine + risperidone/olanzapine while arranging tertiary ECT referral.",
            phase5SynapseLink = "Connect Cotard syndrome (psychotic depression) -> ECT (no absolute contraindication; caution with raised ICP) vs. OCD (SSRI high-dose positive dose-response curve).",
            similarConceptFollowup = "Four days after starting an antipsychotic, the patient develops fever 40°C, lead-pipe rigidity, labile BP, and CK 22,000 U/L. What is the first step? -> Stop antipsychotic immediately + IV fluids/cooling + dantrolene or bromocriptine (NMS)."
        ),

        // 6. DERMATOLOGY
        VignetteEntity(
            id = "vig_derm_01",
            subjectTrackId = SubjectTrack.DERMATOLOGY.id,
            examTracksCsv = "USMLE Step 3,ERMP 2027,NEET-PG",
            confidenceTag = "HIGH",
            title = "SJS/TEN vs. Bullous Pemphigoid vs. Leprosy Type 1 Reaction",
            clinicalVignette = "A 42-year-old man from Ethiopia with borderline tuberculoid leprosy is 3 months into multidrug therapy (MDT: rifampicin, dapsone) when he develops acute painful swelling and erythema of previously quiescent hypopigmented skin plaques along with new tender ulnar nerve enlargement and acute clawing of the 4th and 5th digits. He has no epidermal detachment or mucosal bullae. Which is the MOST APPROPRIATE management?",
            optionA = "Discontinue leprosy MDT permanently and treat as SJS/TEN in a burn unit.",
            optionB = "Continue full-dose MDT without interruption and initiate oral prednisolone (40-60 mg/day) with ulnar nerve splinting.",
            optionC = "Stop dapsone immediately and switch to thalidomide monotherapy for 6 months.",
            optionD = "Reassure the patient and observe without steroids because MDT causes expected flare-ups.",
            optionE = "Perform urgent punch biopsy and withhold all therapy for 3 weeks until histopathology returns.",
            correctOption = "B",
            phase1ProbeHint = "Distinguish a Type 1 (reversal) lepra reaction (Type IV CMI surge in existing plaques + acute neuritis) from Type 2 (ENL) and drug hypersensitivity (SJS/TEN).",
            phase2DeductiveChain = "1) Acute inflammation of pre-existing BT leprosy plaques + acute painful ulnar neuritis/motor deficit within months of starting MDT = **Type 1 (reversal) lepra reaction** (enhanced Th1 cell-mediated immunity). 2) Acute neuritis risks permanent irreversible ulnar palsy/claw hand -> **urgent systemic corticosteroids (prednisolone)** to save nerve function while **CONTINUING MDT** uninterrupted.",
            phase3DistractorAudit = "A||Stopping MDT during a lepra reaction risks bacterial relapse; absence of targetoid mucosal sloughing rules out SJS/TEN.;;" +
                "B||Correct: Continue MDT + immediate prednisolone taper + nerve protection splinting.;;" +
                "C||Thalidomide treats severe Type 2 reaction (erythema nodosum leprosum / ENL, systemic fever + tender nodules in LL/BL), NOT Type 1 reversal reaction, and is strictly teratogenic.;;" +
                "D||Delaying steroids during active motor neuritis causes permanent claw-hand disability.;;" +
                "E||Clinical neuritis is a medical emergency requiring immediate steroid initiation, never a 3-week biopsy delay.",
            phase4RevisionRows = "Type 1 Lepra Reaction||BT/BB/BL; existing plaques inflame + acute neuritis||Continue MDT + Prednisolone (40-60 mg taper);;" +
                "Type 2 Reaction (ENL)||BL/LL; new tender nodules, fever, iritis, orchitis||Continue MDT + Prednisolone / Clofazimine / Thalidomide;;" +
                "Bullous Pemphigoid vs PV||BP: tense bullae, Nikolsky (-), linear IgG BMZ||PV: flaccid, Nikolsky (+), mucosal, net-like desmoglein",
            ethiopianVsInternational = "Both WHO Leprosy Guidelines and Ethiopian STG mandate **never stopping MDT** during Type 1 or Type 2 reactions and starting prednisolone immediately for silent or overt neuritis (<6 months duration).",
            phase5SynapseLink = "Connect Type 1 reversal reaction (Th1 cell-mediated surge) -> IRIS in HIV (immune reconstitution unmasking/worsening latent TB/cryptococcus after starting ART).",
            similarConceptFollowup = "In contrast, an elderly patient on allopurinol develops fever, facial edema, eosinophilia, transaminitis (ALT 640), and morbilliform rash 4 weeks after starting the drug. Diagnosis & genetic risk? -> DRESS syndrome (stop culprit + systemic steroids; allopurinol SJS/DRESS strongly linked to HLA-B*58:01)."
        ),

        // 7. ENT
        VignetteEntity(
            id = "vig_ent_01",
            subjectTrackId = SubjectTrack.ENT.id,
            examTracksCsv = "USMLE Step 3,ERMP 2027,NEET-PG",
            confidenceTag = "HIGH",
            title = "Parapharyngeal Space Abscess vs. Peritonsillar Abscess Airway Triage",
            clinicalVignette = "A 29-year-old man presents 5 days after a mandibular molar extraction with fever 39.2°C, severe trismus, drooling, muffled voice, medial displacement of BOTH the right palatine tonsil AND the posterior tonsillar pillar, and a tense, tender external swelling below the angle of the mandible extending along the sternocleidomastoid. SpO2 is 95%, HR 118/min. Which is the MOST APPROPRIATE initial management sequence?",
            optionA = "Immediate blind needle aspiration of the right anterior tonsillar pillar in the clinic and discharge on oral amoxicillin.",
            optionB = "Immediate airway protection readiness (awake fiberoptic intubation / surgical airway backup), IV broad-spectrum antibiotics covering oral anaerobes + streptococci, and contrast-enhanced CT neck (if airway stable) leading to surgical incision & drainage.",
            optionC = "Wait 48 hours for warm saline gargles and IV penicillin G monotherapy before imaging.",
            optionD = "Immediate rigid esophagoscopy under mask anesthesia.",
            optionE = "Apply warm compresses externally and prescribe NSAIDs for post-extraction jaw pain.",
            correctOption = "B",
            phase1ProbeHint = "Notice the two anatomical clues differentiating parapharyngeal abscess from peritonsillar abscess: posterior tonsillar pillar displacement + external submandibular/upper-neck swelling.",
            phase2DeductiveChain = "1) Mandibular molar infection spreading into the **parapharyngeal space** causes marked trismus, medial push of the tonsil + posterior pillar, and **external neck swelling** (peritonsillar abscess/quinsy stays intraoral and displaces the uvula contralaterally without external neck swelling). 2) Deep neck space abscesses risk sudden airway obstruction, internal jugular thrombophlebitis (Lemierre), and carotid blowout -> secure airway first + IV ampicillin-sulbactam / clindamycin+ceftriaxone + urgent surgical I&D (guided by CECT if stable).",
            phase3DistractorAudit = "A||Blind intraoral needle aspiration of a parapharyngeal abscess risks carotid artery/IJV puncture and misses the deep neck compartment.;;" +
                "B||Correct: Airway safety first, broad anaerobic/aerobic IV antibiotics, CECT if stable, and transcervical/surgical drainage.;;" +
                "C||Waiting 48h without drainage risks descending mediastinitis and airway collapse.;;" +
                "D||Mask induction in trismus + deep neck abscess risks 'can't intubate, can't ventilate' airway loss.;;" +
                "E||Dismissing deep neck abscess with external swelling and drooling as routine post-extraction pain is fatal.",
            phase4RevisionRows = "Peritonsillar (Quinsy)||Intraoral bulge, uvula deviated, no external neck swelling||Needle aspiration / intraoral I&D + IV abx;;" +
                "Parapharyngeal Abscess||Trismus, posterior pillar pushed, external neck swelling||Airway first + CECT + external transcervical I&D;;" +
                "Ludwig Angina||Bilateral submandibular/sublingual woody induration||Elevated tongue -> awake fiberoptic/tracheostomy",
            ethiopianVsInternational = "AAO-HNS and Ethiopian surgical/ENT practice both prioritize awake airway security (tracheostomy kit at bedside if fiberoptic unavailable) + IV ceftriaxone + metronidazole (or ampicillin-sulbactam) + prompt external drainage.",
            phase5SynapseLink = "Connect posterior parapharyngeal space -> carotid sheath (CN IX, X, XI, XII, IJV, ICA) -> Lemierre syndrome (*Fusobacterium necrophorum* septic IJV thrombophlebitis).",
            similarConceptFollowup = "A 58-year-old smoker with a base-of-tongue mass complains of severe right ear pain despite a normal otoscopic exam. Which nerve mediates this referred otalgia? -> Glossopharyngeal nerve (CN IX via Jacobson tympanic branch)."
        ),

        // 8. OPHTHALMOLOGY
        VignetteEntity(
            id = "vig_ophth_01",
            subjectTrackId = SubjectTrack.OPHTHALMOLOGY.id,
            examTracksCsv = "USMLE Step 3,ERMP 2027,NEET-PG",
            confidenceTag = "HIGH",
            title = "Congenital Glaucoma (Buphthalmos) Management & Chemical Burn Priority",
            clinicalVignette = "A 3-month-old infant is brought to the eye clinic for bilateral excessive tearing (epiphora), severe photophobia, and blepharospasm. Exam under sedation reveals horizontal corneal diameters of 12.5 mm bilaterally, corneal clouding with horizontal curvilinear breaks in Descemet's membrane, and IOP of 32 mmHg. Which medication is STRICTLY CONTRAINDICATED while bridging to definitive surgical goniotomy/trabeculotomy?",
            optionA = "Topical timolol 0.25% (used cautiously with punctal occlusion).",
            optionB = "Oral acetazolamide weight-adjusted dosing.",
            optionC = "Topical brimonidine (alpha-2 adrenergic agonist).",
            optionD = "Topical dorzolamide (carbonic anhydrase inhibitor).",
            optionE = "Urgent surgical goniotomy / trabeculotomy.",
            correctOption = "C",
            phase1ProbeHint = "Identify the classic triad (epiphora, photophobia, blepharospasm) + Haab striae -> congenital glaucoma, then recall which glaucoma drop crosses the infant blood-brain barrier to cause apnea.",
            phase2DeductiveChain = "1) Epiphora + photophobia + blepharospasm + corneal diameter >11.5 mm at birth/infancy + **Haab striae** (horizontal Descemet tears) = **primary congenital glaucoma (buphthalmos)** (defective trabecular meshwork/Barkan membrane). 2) Definitive treatment is surgical (goniotomy if clear cornea; trabeculotomy if cloudy). 3) Medical bridge uses CAIs (dorzolamide/acetazolamide) or cautious beta-blockers; **brimonidine** causes life-threatening CNS depression, bradycardia, hypotension, and **apnea** in infants/young children (<2-6 years).",
            phase3DistractorAudit = "A||Timolol requires monitoring for bronchospasm/bradycardia (use 0.25% + punctal occlusion) but is not the classic infant apnea contraindication.;;" +
                "B||Oral acetazolamide is commonly used short-term preoperatively to lower IOP and clear corneal edema.;;" +
                "C||Correct: Brimonidine crosses the immature BBB causing profound somnolence, hypotension, and fatal apnea in infants.;;" +
                "D||Topical dorzolamide is safe and well-tolerated in pediatric glaucoma.;;" +
                "E||Goniotomy/trabeculotomy is the definitive curative surgery once corneal clarity/stabilization permits.",
            phase4RevisionRows = "Congenital Glaucoma Triad||Epiphora + Photophobia + Blepharospasm||Cornea >11.5 mm + Haab striae (horizontal);;" +
                "Contraindicated Drug||Brimonidine (alpha-2 agonist)||Causes infant apnea, bradycardia, coma;;" +
                "Chemical Eye Burn Step 1||Immediate copious irrigation (15-30 min)||BEFORE visual acuity testing or slit-lamp!",
            ethiopianVsInternational = "AAO PPP & Ethiopian ophthalmology protocols both strictly prohibit brimonidine in infants and prioritize early trabeculotomy/goniotomy. Locally in Ethiopia, trachoma control also strictly applies the WHO SAFE strategy (Surgery for trichiasis, Azithromycin mass drug administration, Facial cleanliness, Environmental improvement).",
            phase5SynapseLink = "Connect Haab striae (horizontal Descemet tears in congenital glaucoma) vs. Vogt striae (vertical stromal stress lines in keratoconus) vs. Munson sign (lower lid V-indentation on downgaze).",
            similarConceptFollowup = "A 65-year-old woman with sudden painless monocular vision loss has a pale retina with a cherry-red macula (CRAO). What urgent systemic condition must be excluded immediately in patients >50 years? -> Giant cell arteritis (ESR/CRP + immediate high-dose IV methylprednisolone before temporal artery biopsy)."
        ),

        // 9. INTERNAL MEDICINE
        VignetteEntity(
            id = "vig_im_01",
            subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
            examTracksCsv = "USMLE Step 3,ERMP 2027,NEET-PG,INI-CET",
            confidenceTag = "HIGH",
            title = "Right Ventricular Infarction vs. Post-MI Acute Mitral Regurgitation",
            clinicalVignette = "A 61-year-old man presents 75 minutes after acute crushing chest pain and diaphoresis. BP is 84/52 mmHg, HR 52/min, SpO2 96% on room air. JVP is elevated to 14 cm H2O with Kussmaul sign, and lungs are clear bilaterally. ECG shows 3-mm convex ST elevation in II, III, aVF and 2-mm ST elevation in V4R. In addition to chewed aspirin 325 mg and immediate cath lab activation, what is the MOST APPROPRIATE immediate hemodynamic intervention?",
            optionA = "Sublingual nitroglycerin 0.4 mg + IV morphine 4 mg.",
            optionB = "IV metoprolol 5 mg to reduce heart rate and infarct size.",
            optionC = "Cautious IV 0.9% normal saline bolus (250-500 mL) with frequent lung reassessment.",
            optionD = "IV furosemide 40 mg to reduce elevated jugular venous pressure.",
            optionE = "Urgent bedside pericardiocentesis.",
            correctOption = "C",
            phase1ProbeHint = "Look at the lungs (clear) alongside elevated JVP and lead V4R ST elevation — why is high JVP here NOT pulmonary volume overload?",
            phase2DeductiveChain = "1) Inferior STEMI + V4R STE + hypotension + clear lungs + high JVP = proximal RCA occlusion causing **acute right ventricular myocardial infarction (RVMI)**. 2) The stunned RV depends critically on preload to drive blood across the pulmonary bed into the LV -> **cautious IV isotonic saline** restores LV filling while preparing for **immediate primary PCI**.",
            phase3DistractorAudit = "A||Nitroglycerin and morphine venodilate and abruptly crash RV preload, causing profound hypotension/arrest.;;" +
                "B||Beta-blockers are strictly contraindicated in hypotension (SBP <90), bradycardia (<60), and acute shock (ABCD-P2).;;" +
                "C||Correct: Volume loading restores forward cardiac output across the ischemic RV.;;" +
                "D||Loop diuretics worsen preload depletion in RVMI despite elevated JVP.;;" +
                "E||V4R ST elevation with inferior STE establishes RVMI rather than tamponade.",
            phase4RevisionRows = "RVMI Triad||Hypotension + Clear Lungs + Elevated JVP (V4R STE)||IV NS bolus + Primary PCI; avoid nitrates/BB/diuretics;;" +
                "Day 3 Inferior MI Shock||Pulmonary edema + apical systolic murmur||Posteromedial papillary muscle rupture (acute MR);;" +
                "Anterior MI Day 3-5 Shock||Holosystolic murmur + thrill at LLSB||Ventricular septal rupture (step-up O2 in RV)",
            ethiopianVsInternational = "ACC/AHA STEMI targets PCI <=90-120 min. In Ethiopian hospitals without cath lab access, Ethiopian STG directs IV fibrinolysis (streptokinase/tenecteplase <=30 min) + aspirin/clopidogrel/enoxaparin + cautious NS boluses while strictly avoiding nitrates.",
            phase5SynapseLink = "Connect dual blood supply of anterolateral papillary muscle (LAD + LCx) vs. single blood supply of posteromedial papillary muscle (PDA/RCA) -> why inferior MI causes acute MR.",
            similarConceptFollowup = "Three weeks post-PCI for an anterior MI, the patient has acute stent thrombosis despite taking aspirin + clopidogrel and is homozygous CYP2C19*2/*2. Next antiplatelet? -> Switch clopidogrel to ticagrelor (or prasugrel if no prior stroke/TIA)."
        ),

        // 10. MISCELLANEOUS (FMT / TOXICOLOGY / RADIOLOGY / BIOSTATS)
        VignetteEntity(
            id = "vig_misc_01",
            subjectTrackId = SubjectTrack.MISCELLANEOUS.id,
            examTracksCsv = "USMLE Step 3,ERMP 2027,NEET-PG,FMGE",
            confidenceTag = "HIGH",
            title = "Methanol Poisoning vs. Ethylene Glycol vs. Carbamate/OP Toxicology",
            clinicalVignette = "A 34-year-old man arrives 3 hours after drinking illicit homebrewed alcohol. He reports 'snowfield' blurred vision and epigastric pain. Vitals: BP 118/74 mmHg, HR 104/min, RR 28/min, SpO2 98%. Labs: Na+ 140, K+ 4.4, Cl- 102, HCO3- 10 mEq/L, glucose 95 mg/dL, Cr 1.0 mg/dL, measured serum osmolality 340 mOsm/kg. What is the MOST APPROPRIATE immediate pharmacotherapy?",
            optionA = "Single-dose activated charcoal 50 g PO + IV N-acetylcysteine.",
            optionB = "IV fomepizole loading dose (15 mg/kg) + IV sodium bicarbonate + IV folic acid/leucovorin.",
            optionC = "IV ethanol + IV calcium gluconate + pyridoxine (B6) + thiamine (B1).",
            optionD = "Gastric lavage with potassium permanganate + pralidoxime.",
            optionE = "IV hydroxocobalamin 5 g + 100% hyperbaric oxygen.",
            correctOption = "B",
            phase1ProbeHint = "Calculate both the anion gap (140 - [102+10]) and the osmolar gap (340 - ~290), then match the 'snowfield' visual symptom.",
            phase2DeductiveChain = "1) AG 28 (HAGMA) + Osmolar gap ~50 mOsm/kg + acute visual loss = **methanol poisoning** (metabolized by ADH -> formaldehyde -> **formic acid**, inhibiting retinal cytochrome oxidase). 2) **Fomepizole** competitively blocks ADH (stopping formic acid generation); **NaHCO3** treats severe acidemia and traps formate extracellularly; **folic/folinic acid** accelerates formate oxidation to CO2 + H2O. Arrange urgent hemodialysis if severe acidosis, visual deficit, or methanol >50 mg/dL.",
            phase3DistractorAudit = "A||Alcohols are poorly adsorbed by activated charcoal; NAC is for acetaminophen.;;" +
                "B||Correct: Blocks ADH, corrects acidemia, and accelerates formic acid clearance.;;" +
                "C||Calcium gluconate + B1 + B6 are specific adjuncts for **ethylene glycol** (oxalic acid -> hypocalcemia + envelope crystals); ethanol is second-line when fomepizole is unavailable.;;" +
                "D||Pralidoxime reactivates AChE in organophosphate poisoning (avoid in carbamates); lavage at 3h after liquid alcohol is futile.;;" +
                "E||Hydroxocobalamin treats cyanide; hyperbaric O2 treats severe CO poisoning.",
            phase4RevisionRows = "Methanol||Formic acid -> Ocular ('snowfield')||Fomepizole + Folate + NaHCO3 + HD;;" +
                "Ethylene Glycol||Oxalic acid -> Hypocalcemia + Envelope crystals||Fomepizole + B1/B6 + Ca gluconate + HD;;" +
                "OP vs Carbamate||OP: irreversible aging; Carbamate: reversible||OP: Atropine+PAM+Diazepam; Carbamate: NO PAM",
            ethiopianVsInternational = "AACT/EXTRIP guidelines recommend fomepizole first-line. In Ethiopian settings where fomepizole is unavailable, **IV or oral ethanol** (target serum ethanol 100-150 mg/dL) + folic acid + NaHCO3 + urgent hemodialysis referral saves vision and life.",
            phase5SynapseLink = "Connect formic acid + cyanide + CO + H2S + sodium azide -> all inhibit **Complex IV (cytochrome c oxidase)** of the mitochondrial ETC.",
            similarConceptFollowup = "How does gastric lavage rule differ if a patient ingests concentrated phenol (carbolic acid) vs. sulfuric acid? -> Corrosives generally contraindicate lavage due to perforation, EXCEPT carbolic acid (phenol), which hardens the stomach wall into a leathery coat."
        )
    )

    val seedAnkiCards: List<AnkiCardEntity> = listOf(
        // CLOZE TSV TRACK
        AnkiCardEntity(
            id = "anki_c_01",
            track = AnkiCardTrack.CLOZE_TSV.name,
            subjectTrackId = SubjectTrack.PEDIATRICS.id,
            front = "In pediatric DKA with cerebral edema, intubate ONLY when losing {{c1::Kussmaul respiratory drive}}, give pre-induction {{c1::3% hypertonic saline}} + reduced ketamine, actively {{c1::hyperventilate}} during induction, and match pre-intubation {{c1::low PaCO2}} initially.",
            back = "Apneic RSI or normalizing PaCO2 to 4.5 kPa collapses pH (e.g., 6.9 -> 6.75) and precipitates cardiac arrest/coning.",
            extra = "Target TV 10 mL/kg, moderate RR, PEEP 5; avoid routine NaHCO3.",
            confidenceTag = "HIGH"
        ),
        AnkiCardEntity(
            id = "anki_c_02",
            track = AnkiCardTrack.CLOZE_TSV.name,
            subjectTrackId = SubjectTrack.PEDIATRICS.id,
            front = "Post-ROSC pediatric neuroprotection targets: SpO2 {{c1::94-98%}}, PaCO2 {{c1::4.5-6.0 kPa}}, temperature {{c1::36.0-37.5°C}}, and load {{c1::levetiracetam 40 mg/kg IV}} for masked subclinical seizures.",
            back = "THAPCA-OH showed normothermia equals hypothermia; every 0.1°C >37.5°C increases mortality ~10%.",
            extra = "Treat hypoglycemia aggressively; watch-and-wait non-diabetic stress hyperglycemia.",
            confidenceTag = "HIGH"
        ),
        AnkiCardEntity(
            id = "anki_c_03",
            track = AnkiCardTrack.CLOZE_TSV.name,
            subjectTrackId = SubjectTrack.ETHICS.id,
            front = "Ethiopian legal reference: verify the current law and any implementing directive before relying on this point. Do not apply a general 3-professional rule to withdrawal of care.",
            back = "Verify applicable Ethiopian law and implementing directives before relying on withdrawal-of-care requirements. Palliative symptom relief follows the doctrine of double effect.",
            extra = "ERMP 2027 Localized Ethics — flagged [CHECK].",
            confidenceTag = "CHECK"
        ),
        AnkiCardEntity(
            id = "anki_c_04",
            track = AnkiCardTrack.CLOZE_TSV.name,
            subjectTrackId = SubjectTrack.GYNOBS.id,
            front = "Under WHO 2025 PPH Guidelines, trigger the 5-in-1 {{c1::E-MOTIVE}} bundle at {{c1::>=300 mL}} blood loss if accompanied by abnormal vital signs (or {{c1::>=500 mL}} regardless of vitals).",
            back = "E-MOTIVE = Early detection drape, Massage, Oxytocic, Tranexamic acid 1 g IV <=3h, IV fluids, Exam/Escalation.",
            extra = "For MgSO4 toxicity (lost DTRs/RR <12), stop MgSO4 + give IV calcium gluconate 1 g.",
            confidenceTag = "HIGH"
        ),
        AnkiCardEntity(
            id = "anki_c_05",
            track = AnkiCardTrack.CLOZE_TSV.name,
            subjectTrackId = SubjectTrack.SURGERY.id,
            front = "In ATLS 11th Ed., massive hemothorax requires emergency thoracotomy for {{c1::>=1,500 mL}} immediate chest tube blood OR {{c1::>=200 mL/h for 2-4 hours}} with persistent instability.",
            back = "Never clamp a chest tube for arterial bleeding; resuscitate with 1:1:1 RBC:FFP:platelets + TXA <=3h.",
            extra = "Flat neck veins + dullness = hemothorax (vs distended neck veins + hyperresonance = tension PTX).",
            confidenceTag = "HIGH"
        ),
        AnkiCardEntity(
            id = "anki_c_06",
            track = AnkiCardTrack.CLOZE_TSV.name,
            subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
            front = "Right ventricular MI (II, III, aVF STE + {{c1::V4R STE}} + clear lungs + high JVP) requires cautious {{c1::IV normal saline}} and strictly avoids {{c1::nitrates and beta-blockers}}.",
            back = "Preload-dependent RV relies on Frank-Starling filling until primary PCI (or fibrinolysis <=30m locally).",
            extra = "Day 3 inferior MI shock + pulmonary edema + apical murmur = posteromedial papillary muscle rupture.",
            confidenceTag = "HIGH"
        ),
        AnkiCardEntity(
            id = "anki_c_07",
            track = AnkiCardTrack.CLOZE_TSV.name,
            subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
            front = "{{c1::Suzetrigine}} selectively inhibits {{c1::NaV1.8}} channels in peripheral DRG nociceptors for acute pain without {{c1::QTc prolongation}}; {{c1::Resmetirom}} is a selective {{c1::THR-beta}} agonist for F2-F3 MASH.",
            back = "Nirsevimab uses YTE triple Fc substitution for ~5-month RSV coverage; Mavacamten inhibits cardiac myosin in oHCM.",
            extra = "Avoid strong CYP3A inhibitors with suzetrigine.",
            confidenceTag = "HIGH"
        ),
        AnkiCardEntity(
            id = "anki_c_08",
            track = AnkiCardTrack.CLOZE_TSV.name,
            subjectTrackId = SubjectTrack.OPHTHALMOLOGY.id,
            front = "In congenital glaucoma (buphthalmos: epiphora, photophobia, blepharospasm, {{c1::Haab striae}}), topical {{c1::brimonidine}} is strictly contraindicated due to {{c1::infant apnea and CNS depression}}.",
            back = "Horizontal corneal diameter >11.5 mm at birth; definitive cure = surgical goniotomy / trabeculotomy.",
            extra = "In chemical eye burns, irrigate immediately for 15-30 min BEFORE visual acuity testing.",
            confidenceTag = "HIGH"
        ),
        AnkiCardEntity(
            id = "anki_c_09",
            track = AnkiCardTrack.CLOZE_TSV.name,
            subjectTrackId = SubjectTrack.ENT.id,
            front = "{{c1::Parapharyngeal space abscess}} presents with prominent trismus, medial displacement of the tonsil AND posterior pillar, plus {{c1::external neck swelling}}, whereas peritonsillar abscess stays {{c1::intraoral}}.",
            back = "Secure airway first (risk of sudden obstruction & carotid sheath Lemierre/erosion) before CECT and transcervical I&D.",
            extra = "Base-of-tongue CA refers ear pain via CN IX (Jacobson nerve).",
            confidenceTag = "HIGH"
        ),
        AnkiCardEntity(
            id = "anki_c_10",
            track = AnkiCardTrack.CLOZE_TSV.name,
            subjectTrackId = SubjectTrack.MISCELLANEOUS.id,
            front = "Methanol -> {{c1::formic acid}} (ocular toxicity -> {{c1::fomepizole + folic acid + NaHCO3}}); Ethylene glycol -> {{c1::oxalic acid}} (hypocalcemia + envelope crystals -> {{c1::fomepizole + B1/B6 + calcium gluconate}}).",
            back = "Hemodialysis indicated for severe acidemia, end-organ toxicity, or refractory levels.",
            extra = "Ethiopian fallback when fomepizole absent: IV/PO ethanol + folate + NaHCO3.",
            confidenceTag = "HIGH"
        ),
        AnkiCardEntity(
            id = "anki_c_11",
            track = AnkiCardTrack.CLOZE_TSV.name,
            subjectTrackId = SubjectTrack.MISCELLANEOUS.id,
            front = "PSGN (child, 2-3w post-strep): low C3, {{c1::starry-sky IF}}, {{c1::subepithelial humps}} on EM; Alport (alpha-5 type IV collagen): negative IF, {{c1::basket-weave GBM}} on EM.",
            back = "IgA nephropathy = adult 2-3d synpharyngitic hematuria with normal C3; Goodpasture = alpha-3 type IV collagen linear IgG IF.",
            extra = "Glomerular hematuria shows RBC casts + dysmorphic RBCs.",
            confidenceTag = "HIGH"
        ),
        AnkiCardEntity(
            id = "anki_c_12",
            track = AnkiCardTrack.CLOZE_TSV.name,
            subjectTrackId = SubjectTrack.DERMATOLOGY.id,
            front = "In a leprosy {{c1::Type 1 reversal reaction}} (inflamed plaques + acute ulnar neuritis), {{c1::continue full MDT}} uninterrupted and immediately start {{c1::oral prednisolone}}.",
            back = "Stopping MDT risks relapse; delaying steroids causes permanent claw-hand motor palsy.",
            extra = "Type 2 ENL adds tender nodules/fever -> continue MDT + steroids / clofazimine / thalidomide.",
            confidenceTag = "HIGH"
        ),

        // VIGNETTE BASIC HTML TRACK (Single | separator; internal pipes replaced by /)
        AnkiCardEntity(
            id = "anki_v_01",
            track = AnkiCardTrack.VIGNETTE_BASIC_HTML.name,
            subjectTrackId = SubjectTrack.PEDIATRICS.id,
            front = "<b>Pediatrics / Step 3:</b> 5yo girl in DKA (pH 6.90, PaCO2 1.5 kPa, BE -27) with cerebral edema drops RR 48 -> 22/min (GCS 5).<br><i>What is the safest intubation & ventilation strategy?</i><br>A) Propofol apneic RSI, PaCO2 5.0<br>B) 3% HTS + reduced ketamine + rocuronium + active hyperventilation; TV 10 mL/kg, RR 30, PEEP 5<br>C) Pre-intubation NaHCO3 + NG + CVL<br>D) Defer intubation + repeat mannitol<br>E) Midazolam + RR 52, PEEP 10",
            back = "<b>Correct: B</b><br><br><b>Chain:</b> Losing Kussmaul drive requires intubation, but apneic RSI or normalizing PaCO2 drops pH to ~6.75 -> arrest/coning.<br><b>Audit:</b> Propofol/apnea (A) = arrest / NaHCO3+NG (C) = worsens edema / Deferring (D) = hypercapnic death / RR 52 (E) = breath-stacking.",
            extra = "Ethiopian bridge: Mannitol 0.5-1 g/kg + manual hyperventilation matching pre-intubation RR.",
            confidenceTag = "HIGH"
        ),
        AnkiCardEntity(
            id = "anki_v_02",
            track = AnkiCardTrack.VIGNETTE_BASIC_HTML.name,
            subjectTrackId = SubjectTrack.ETHICS.id,
            front = "<b>Ethics (ERMP 2027 — [CHECK]):</b> 74yo man in Ethiopian ICU has irreversible coma x 18d with valid advance directive refusing prolonged ventilation; family requests withdrawal.<br><i>Ethiopian legal reference: verify the current law and any implementing directive before relying on this point. Do not apply a general 3-professional rule to withdrawal of care.</i>",
            back = "<b>Flagged [CHECK]</b><br><br>Ethiopian legal reference: verify the current law and any implementing directive before relying on this point. Do not apply a general 3-professional rule to withdrawal of care.",
            extra = "USMLE Step 3 uses living will > healthcare proxy > next-of-kin hierarchy.",
            confidenceTag = "CHECK"
        ),
        AnkiCardEntity(
            id = "anki_v_03",
            track = AnkiCardTrack.VIGNETTE_BASIC_HTML.name,
            subjectTrackId = SubjectTrack.SURGERY.id,
            front = "<b>Surgery / ATLS 11th:</b> 34yo motorcycle crash: BP 78/48, HR 132, flat neck veins, dull right chest; 32-Fr ICD drains 1,700 mL immediately + 260 mL/h x 2h.<br><i>Next best step?</i><br>A) Clamp ICD + chest CTA<br>B) Immediate emergency thoracotomy<br>C) 3 L LR bolus to SBP 120<br>D) Second ICD + observe 4h<br>E) Pericardiocentesis + DPL",
            back = "<b>Correct: B</b><br><br><b>Chain:</b> Initial >=1,500 mL or >=200 mL/h x 2-4h with instability meets massive hemothorax thoracotomy criteria.<br><b>Audit:</b> Clamping/CTA (A) = tension + fatal delay / 3 L LR (C) = dilutional coagulopathy / Observe (D) = exsanguination / Pericardiocentesis (E) = flat neck veins exclude tamponade.",
            extra = "Use 1:1:1 blood products + TXA <=3h.",
            confidenceTag = "HIGH"
        ),
        AnkiCardEntity(
            id = "anki_v_04",
            track = AnkiCardTrack.VIGNETTE_BASIC_HTML.name,
            subjectTrackId = SubjectTrack.GYNOBS.id,
            front = "<b>OB/GYN (WHO 2025):</b> Pre-eclamptic on MgSO4 2 g/h develops 350 mL PPH with HR 122, BP 88/54, RR 9/min, absent DTRs, UO 35 mL/4h.<br><i>Immediate dual action?</i><br>A) Wait for 500 mL + halve MgSO4<br>B) Stop MgSO4 + IV Ca gluconate 1 g + WHO 2025 E-MOTIVE PPH bundle<br>C) Ergometrine IM + await serum Mg<br>D) Spinal anesthesia + uterine exploration<br>E) IV labetalol 20 mg",
            back = "<b>Correct: B</b><br><br><b>Chain:</b> Oliguria precipitated Mg toxicity -> stop MgSO4 + Ca gluconate 1 g; >=300 mL + shock triggers WHO 2025 E-MOTIVE immediately.<br><b>Audit:</b> Wait 500 mL (A) = violates 2025 update / Ergometrine+await Mg (C) = HTN stroke + apnea / Spinal (D) = shock collapse / Labetalol (E) = worsens hypotension.",
            extra = "WHO 2025 E-MOTIVE: Early drape, Massage, Oxytocic, TXA 1 g, IV fluids, Exam.",
            confidenceTag = "HIGH"
        ),
        AnkiCardEntity(
            id = "anki_v_05",
            track = AnkiCardTrack.VIGNETTE_BASIC_HTML.name,
            subjectTrackId = SubjectTrack.PSYCHIATRY.id,
            front = "<b>Psychiatry / Step 3:</b> 66yo depressed woman stops drinking fluids (Na+ 149, BUN 38) calmly stating her stomach rotted away and she is dead.<br><i>Diagnosis & next step?</i><br>A) Capgras / respect refusal<br>B) Cotard syndrome / lacks capacity -> IV fluids + ECT or antidepressant+antipsychotic<br>C) Fregoli / outpatient SSRI<br>D) Ganser / show normal CT<br>E) IV haloperidol 20 mg alone",
            back = "<b>Correct: B</b><br><br><b>Chain:</b> Nihilistic delusion in psychotic depression = Cotard syndrome, invalidating medical capacity.<br><b>Audit:</b> Respecting delusional refusal (A) = fatal / Outpatient SSRI (C) = unsafe / Arguing (D) = ineffective / IV haloperidol alone (E) = misses fluids & depression.",
            extra = "Watch for NMS (lead-pipe rigidity + high CK) -> stop neuroleptic + dantrolene.",
            confidenceTag = "HIGH"
        ),
        AnkiCardEntity(
            id = "anki_v_06",
            track = AnkiCardTrack.VIGNETTE_BASIC_HTML.name,
            subjectTrackId = SubjectTrack.MISCELLANEOUS.id,
            front = "<b>Toxicology / Step 3:</b> 34yo man 3h post-homebrew alcohol has 'snowfield' vision, RR 28, Na+ 140, Cl- 102, HCO3- 10, measured Osm 340.<br><i>Immediate pharmacotherapy?</i><br>A) Charcoal + NAC<br>B) IV fomepizole + NaHCO3 + IV folic acid/leucovorin<br>C) Ethanol + Ca gluconate + B1 + B6<br>D) Lavage + pralidoxime<br>E) Hydroxocobalamin + HBO2",
            back = "<b>Correct: B</b><br><br><b>Chain:</b> AG 28 + Osm gap ~50 + visual toxicity = methanol (formic acid).<br><b>Audit:</b> Charcoal/NAC (A) = alcohols poorly bound / Ca+B1+B6 (C) = ethylene glycol / Pralidoxime (D) = OP / Hydroxocobalamin (E) = cyanide.",
            extra = "Ethiopian fallback: IV/PO ethanol + folate + NaHCO3 + HD referral.",
            confidenceTag = "HIGH"
        )
    )
}
