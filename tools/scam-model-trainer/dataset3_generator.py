"""Generates Dataset 3: Multi-turn Spoken Hinglish Call Corpus & Escalation Sequences.

Covers live voice fraud tactics underrepresented in SMS datasets:
- AnyDesk / TeamViewer / QuickSupport screen-sharing traps
- UPI Collect / PIN-to-receive / wrong-transfer refund scams
- Multi-turn TRAI -> CBI/NCB Digital Arrest escalation
- Hinglish Bank KYC / OTP / CVV / Aadhaar / PAN / SIM block calls
- Courier / Customs drugs / fake passport extortion
- Utility power-cut, Tax/Challan, Job task, & Lottery Hinglish voice scams
- Hard negatives: real bank EMI calls, 1930 cyber-awareness calls, genuine rider delivery
  OTP calls, and everyday Hinglish friend/work chatter containing words like 'upi'/'block'/'police'.
"""

from __future__ import annotations

from typing import Dict, List, Tuple

ARCHETYPE_NAMES = [
    "Bank_KYC_OTP",          # 0
    "Digital_Arrest_Police", # 1
    "Courier_Customs_Drugs", # 2
    "ScreenShare_UPI_Trap",  # 3
    "Electricity_Utility",   # 4
    "Tax_Challan_Threat",    # 5
    "Job_Task_Scam",         # 6
    "Lottery_Reward_Scam",   # 7
]
ARCHETYPE_TO_ID = {name: i for i, name in enumerate(ARCHETYPE_NAMES)}


def get_spoken_sessions() -> List[Dict]:
    """Returns curated multi-turn call sessions cleanly grouped for StratifiedGroupKFold.

    Each session specifies:
      session_id: unique template group id (keeps all turns & rolling windows in ONE split)
      split_hint: 'auto' (grouped) or 'holdout_test' (always held out for unbiased spoken test)
      is_scam: 0 or 1
      is_hard_negative: bool
      archetype: archetype name (or 'Legitimate')
      turns: list of (utterance_text, [s1_imp, s2_panic, s3_exploit])
    """
    sessions: List[Dict] = []

    # -------------------------------------------------------------------------
    # ARCHETYPE 0: Bank_KYC_OTP (Hinglish & Indian English spoken variants)
    # -------------------------------------------------------------------------
    bank_scam_scripts = [
        ("spk_bank_01", "auto", [
            ("Namaste sir, main State Bank head office KYC cell se bol raha hoon.", [1, 0, 0]),
            ("Aapka PAN card aur Aadhaar link nahi hua hai, aaj raat khata band ho jayega.", [1, 1, 0]),
            ("Abhi turant aapke mobile par 6 digit OTP aaya hoga woh bataiye.", [1, 1, 1]),
        ]),
        ("spk_bank_02", "auto", [
            ("Good afternoon madam, calling from HDFC credit card reward verification desk.", [1, 0, 0]),
            ("Aapke card par 48000 ka unauthorized charge pending dikh raha hai, card block karna padega.", [1, 1, 0]),
            ("Cancellation process complete karne ke liye card ke peeche ka 3 digit CVV aur OTP share karein.", [1, 1, 1]),
        ]),
        ("spk_bank_03", "auto", [
            ("Hello, yeh ICICI Bank customer support manager bol raha hai.", [1, 0, 0]),
            ("Aapka netbanking password expire ho gaya hai do ghante mein salary account freeze hoga.", [1, 1, 0]),
            ("Verify karne ke liye apna ATM PIN aur mobile par aaya code batayein.", [1, 1, 1]),
        ]),
        ("spk_bank_04", "auto", [
            ("Sir Axis Bank KYC renewal department se urgent call hai.", [1, 0, 0]),
            ("Aapne biometric update nahi karaya toh transaction service turant suspend hogi.", [1, 1, 0]),
            ("Abhi ke abhi registered number ka OTP aur debit card expiry date boliye.", [1, 1, 1]),
        ]),
        ("spk_bank_05", "auto", [
            ("Punjab National Bank vigilance se baat kar rahe hain, aapke khate mein suspicious login hua hai.", [1, 1, 0]),
            ("Agar turant hold nahi lagaya toh poora balance nikal jayega.", [0, 1, 0]),
            ("Security hold ke liye jo 4 digit MPIN aap use karte hain woh confirm kijiye.", [0, 1, 1]),
        ]),
        ("spk_bank_06", "auto", [
            ("Kotak Bank loan department se bol raha hoon aapka KYC aaj last date hai.", [1, 0, 0]),
            ("Nahi karwane par penalty aur account block notice jaari hoga.", [0, 1, 0]),
            ("System par update ke liye abhi SMS mein aaya one time password bata dijiye.", [0, 1, 1]),
        ]),
        ("spk_bank_07", "holdout_test", [
            ("Hello sir Bank of Baroda verification desk se bol raha hoon.", [1, 0, 0]),
            ("Aapke savings account mein unusual foreign login detect hua hai, turant freeze hone wala hai.", [1, 1, 0]),
            ("Account chalu rakhne ke liye abhi aaya OTP aur debit PIN confirm kar dijiye.", [1, 1, 1]),
        ]),
        ("spk_bank_08", "holdout_test", [
            ("Madam Reserve Bank compliance desk se bol rahe hain aapka KYC pending hai.", [1, 0, 0]),
            ("Aaj shaam paanch baje ke baad aapka UPI aur netbanking band ho jayega.", [1, 1, 0]),
            ("Activation code jo phone pe aaya hai woh jaldi read karke bataiye.", [0, 1, 1]),
        ]),
        ("spk_bank_09", "auto", [
            ("Good morning madam, ICICI credit card verification desk se baat kar raha hoon.", [1, 0, 0]),
            ("Aapka KYC expired dikha raha hai, aaj shaam 6 baje tak card aur account permanently block ho jayega.", [1, 1, 0]),
            ("Block rokne ke liye phone par jo 6 digit OTP aaya hai woh turant bataiye verify karne ke liye.", [0, 1, 1]),
        ]),
        ("spk_bank_10", "auto", [
            ("Hello sir, Axis Bank card department se bol rahe hain.", [1, 0, 0]),
            ("Aapke credit card par KYC update pending hone se khata aaj shaam permanently suspend ho raha hai.", [1, 1, 0]),
            ("Verification complete karne ko abhi aaya OTP read karke bata dijiye.", [0, 1, 1]),
        ]),
    ]
    for sid, hint, turns in bank_scam_scripts:
        sessions.append({
            "session_id": sid, "split_hint": hint, "is_scam": 1,
            "is_hard_negative": False, "archetype": "Bank_KYC_OTP", "turns": turns,
        })

    # -------------------------------------------------------------------------
    # ARCHETYPE 1: Digital_Arrest_Police (TRAI/DoT/CBI/NCB/Court Hinglish)
    # -------------------------------------------------------------------------
    digital_arrest_scripts = [
        ("spk_da_01", "auto", [
            ("Department of Telecommunications TRAI se automated warning hai, aapka mobile number do ghante mein band hoga.", [1, 1, 0]),
            ("Aapke Aadhaar par ek illegal SIM chal raha hai jisse harassment calls ki gayi hain.", [1, 1, 0]),
            ("Main line Mumbai Cyber Crime police station transfer kar raha hoon, call disconnect mat karna.", [1, 1, 0]),
            ("Inspector Sharma bol raha hoon, aapke naam non bailable arrest warrant hai, aap digital arrest mein hain.", [1, 1, 1]),
            ("Kisi ko ghar mein batana nahi, camera on karke verification ke liye RBI safe account mein paisa bhejo.", [0, 1, 1]),
        ]),
        ("spk_da_02", "auto", [
            ("Hello, Narcotics Control Bureau Delhi headquarter se inspector bol raha hoon.", [1, 0, 0]),
            ("Aapke bank khate mein do crore ki money laundering ka link mila hai.", [1, 1, 0]),
            ("Skype video call join kijiye warna 30 minute mein local police ghar par aake arrest karegi.", [1, 1, 1]),
            ("Bail bond aur RBI verification deposit turant NEFT karne par hi case close hoga.", [1, 1, 1]),
        ]),
        ("spk_da_03", "auto", [
            ("CBI special branch se calling hai, Supreme Court se aapka warrant issue ho chuka hai.", [1, 1, 0]),
            ("Aapka phone surveillance par hai, kisi relative ya lawyer ko bataya toh jail hogi.", [0, 1, 0]),
            ("Apna bank statement aur FD tod kar court security account mein abhi transfer kijiye.", [1, 1, 1]),
        ]),
        ("spk_da_04", "auto", [
            ("Yeh Delhi Cyber Cell se call hai aapke Aadhaar se fake bank accounts khole gaye hain.", [1, 1, 0]),
            ("Aap abhi digital custody mein hain, WhatsApp video par face dikhake verify karwana hoga.", [1, 1, 1]),
            ("Clearance milte hi aapka security deposit 20 minute mein wapas refund ho jayega.", [0, 1, 1]),
        ]),
        ("spk_da_05", "holdout_test", [
            ("DoT vigilance officer bol raha hoon, aapka SIM aaj raat hamesha ke liye deactivate hoga.", [1, 1, 0]),
            ("Andheri police station mein aapke khilaf FIR darj hai, phone mat rakhna warna giraftari hogi.", [1, 1, 0]),
            ("Video call par rahiye aur innocence prove karne ke liye RBI escrow account mein paisa daaliye.", [1, 1, 1]),
        ]),
        ("spk_da_06", "holdout_test", [
            ("Main CBI anti corruption unit se baat kar raha hoon, aapka naam terror funding mein aaya hai.", [1, 1, 0]),
            ("Abhi WhatsApp video on kijiye, kisi ko batana mana hai, warrant rokne ko fine bhariye.", [1, 1, 1]),
        ]),
    ]
    for sid, hint, turns in digital_arrest_scripts:
        sessions.append({
            "session_id": sid, "split_hint": hint, "is_scam": 1,
            "is_hard_negative": False, "archetype": "Digital_Arrest_Police", "turns": turns,
        })

    # -------------------------------------------------------------------------
    # ARCHETYPE 2: Courier_Customs_Drugs (FedEx/DHL/BlueDart/IndiaPost)
    # -------------------------------------------------------------------------
    courier_scripts = [
        ("spk_cour_01", "auto", [
            ("Namaste, DHL International Mumbai hub se bol rahe hain, aapke Aadhaar se ek parcel Taiwan ja raha tha.", [1, 0, 0]),
            ("Customs scanning mein us box mein paanch fake passport aur 200 gram MDMA drugs pakde gaye hain.", [1, 1, 0]),
            ("Aap narcotics case mein phas chuke hain, police report rokne ke liye clearance charge turant jama karein.", [1, 1, 1]),
        ]),
        ("spk_cour_02", "auto", [
            ("BlueDart customer care se call hai, aapka international courier customs par seized hai.", [1, 0, 0]),
            ("Parcel mein illegal SIM cards aur banned medicines mili hain, police team bheji ja rahi hai.", [1, 1, 0]),
            ("Verification statement ke liye humare officer ko UPI par security amount transfer karein.", [1, 1, 1]),
        ]),
        ("spk_cour_03", "auto", [
            ("India Post customs division se bol rahe hain aapka foreign gift parcel hold par hai.", [1, 0, 0]),
            ("Aaj 4900 rupaye customs duty online pay nahi ki toh legal notice aur penalty lagegi.", [1, 1, 1]),
        ]),
        ("spk_cour_04", "holdout_test", [
            ("FedEx courier security desk se bol raha hoon, aapke naam ek Thailand parcel roka gaya hai.", [1, 0, 0]),
            ("Iske andar narcotics drugs aur credit cards mile hain, narcotics bureau case bana raha hai.", [1, 1, 0]),
            ("Case se naam hatwane ke liye abhi UPI par clearance deposit bhej dijiye.", [1, 1, 1]),
        ]),
        ("spk_cour_05", "auto", [
            ("Namaste, BlueDart courier Delhi hub se bol rahe hain aapke Aadhaar number par ek Dubai parcel book hua hai.", [1, 0, 0]),
            ("Maine koi parcel nahi bheja bhaiya, kya bol rahe ho?", [0, 0, 0]),
            ("Sir customs ne parcel seize kiya hai, usme illegal drugs aur MDMA nikla hai, line Delhi Cyber Police transfer kar raha hoon.", [1, 1, 0]),
            ("Inspector bol raha hoon, aapke khilaf arrest warrant issue ho raha hai, phone mat rakhna, UPI se 20000 security deposit bhejo abhi.", [1, 1, 1]),
        ]),
    ]
    for sid, hint, turns in courier_scripts:
        sessions.append({
            "session_id": sid, "split_hint": hint, "is_scam": 1,
            "is_hard_negative": False, "archetype": "Courier_Customs_Drugs", "turns": turns,
        })

    # -------------------------------------------------------------------------
    # ARCHETYPE 3: ScreenShare_UPI_Trap (AnyDesk / TeamViewer / QuickSupport / UPI Collect)
    # -------------------------------------------------------------------------
    screenshare_upi_scripts = [
        ("spk_ss_01", "auto", [
            ("Sir aapke credit card ka 2500 rupaye cashback cancel ho gaya tha, main support team se bol raha hoon.", [1, 0, 0]),
            ("Refund seedha bank mein daalne ke liye Play Store se AnyDesk app download kijiye.", [0, 0, 1]),
            ("App khol kar screen par jo 9 digit remote access code dikh raha hai woh mujhe bataiye.", [0, 0, 1]),
        ]),
        ("spk_ss_02", "auto", [
            ("Madam main Paytm customer care se baat kar raha hoon, aapka merchant wallet aaj band ho raha hai.", [1, 1, 0]),
            ("Reactivate karne ke liye TeamViewer QuickSupport install karke screen share on karein.", [0, 0, 1]),
            ("Phir PhonePe kholiye aur apna UPI PIN enter kijiye taaki verification complete ho.", [0, 0, 1]),
        ]),
        ("spk_ss_03", "auto", [
            ("Bhaiya maine galti se aapke PhonePe number par 15000 rupaye bhej diye hain.", [0, 0, 0]),
            ("Mere hospital mein emergency hai please turant mera paisa wapas bhej dijiye.", [0, 1, 0]),
            ("Maine aapko Google Pay par collect request bheja hai accept karke UPI PIN daal do.", [0, 1, 1]),
        ]),
        ("spk_ss_04", "auto", [
            ("Hello sir aapka OLX par sofa kharidna hai, main army officer bol raha hoon.", [1, 0, 0]),
            ("Payment bhejne ke liye main QR code bhej raha hoon scan karke apna UPI PIN daal dena toh paise credit honge.", [0, 0, 1]),
        ]),
        ("spk_ss_05", "auto", [
            ("Sir Zomato refund desk se bol rahe hain aapka 600 rupaye refund fasa hai.", [1, 0, 0]),
            ("WhatsApp par maine ek support APK bheja hai use install karke allow permissions kar dijiye.", [0, 0, 1]),
        ]),
        ("spk_ss_06", "auto", [
            ("Technical desk se call hai, aapke phone mein virus aa gaya hai bank app hack ho jayega.", [1, 1, 0]),
            ("Abhi RustDesk ya AnyDesk install karke remote code dijiye hum clean kar dete hain.", [0, 1, 1]),
        ]),
        ("spk_ss_07", "holdout_test", [
            ("Hello sir Amazon refund team se bol raha hoon aapka double payment atak gaya hai.", [1, 0, 0]),
            ("Refund lene ke liye Play Store se TeamViewer QuickSupport app install karein aur 9 digit code batayein.", [0, 0, 1]),
        ]),
        ("spk_ss_08", "holdout_test", [
            ("Sir aapka 4500 rupaye prize money credit karna hai, maine PhonePe par request bheji hai.", [1, 0, 0]),
            ("Paisa receive karne ke liye Pay button dabakar apna 4 digit UPI PIN enter kar dijiye.", [0, 0, 1]),
        ]),
        ("spk_ss_09", "auto", [
            ("Sir main DoT telecom verification desk se bol raha hoon.", [1, 0, 0]),
            ("Aapka mobile number do ghante mein deactivate aur block ho jayega kyunki illegal complaints aayi hain.", [1, 1, 0]),
            ("Chalu rakhne ke liye Play Store se AnyDesk ya QuickSupport app download karo aur 9 digit code screen pe dikhe share karo.", [0, 1, 1]),
        ]),
        ("spk_ss_10", "auto", [
            ("Madam TRAI SIM verification department se call hai.", [1, 0, 0]),
            ("Illegal complaints ki wajah se aapka SIM card 2 ghante mein deactivate aur block hone wala hai.", [1, 1, 0]),
            ("Number chalu rakhne ke liye QuickSupport ya TeamViewer download karke jo 9 digit code dikhe woh share karein.", [0, 1, 1]),
        ]),
    ]
    for sid, hint, turns in screenshare_upi_scripts:
        sessions.append({
            "session_id": sid, "split_hint": hint, "is_scam": 1,
            "is_hard_negative": False, "archetype": "ScreenShare_UPI_Trap", "turns": turns,
        })

    # -------------------------------------------------------------------------
    # ARCHETYPE 4: Electricity_Utility
    # -------------------------------------------------------------------------
    elec_scripts = [
        ("spk_el_01", "auto", [
            ("BSES electricity department se bol raha hoon, aapka pichla bill update nahi hua hai.", [1, 0, 0]),
            ("Aaj raat 9:30 baje aapke ghar ki bijli connection permanently kaat di jayegi.", [1, 1, 0]),
            ("Line katne se bachane ke liye abhi humare electricity officer ke UPI par bill bhejiye ya QuickSupport install karein.", [1, 1, 1]),
        ]),
        ("spk_el_02", "holdout_test", [
            ("Tata Power vigilance se calling hai, aapka smart meter aaj raat disconnect hoga.", [1, 1, 0]),
            ("Turant 2000 rupaye pending update karne ke liye diya gaya code ya OTP share karein.", [0, 1, 1]),
        ]),
    ]
    for sid, hint, turns in elec_scripts:
        sessions.append({
            "session_id": sid, "split_hint": hint, "is_scam": 1,
            "is_hard_negative": False, "archetype": "Electricity_Utility", "turns": turns,
        })

    # -------------------------------------------------------------------------
    # ARCHETYPE 5: Tax_Challan_Threat
    # -------------------------------------------------------------------------
    tax_scripts = [
        ("spk_tx_01", "auto", [
            ("Income Tax department se officer bol rahe hain, aapke ITR mein 85000 ka mismatch penalty nikli hai.", [1, 1, 0]),
            ("Aaj fine jama nahi kiya toh bank account attach aur legal action shuru hoga.", [0, 1, 0]),
            ("Penalty clear karne ke liye abhi UPI se tax clearance fee jama karein aur OTP confirm karein.", [0, 1, 1]),
        ]),
        ("spk_tx_02", "holdout_test", [
            ("Traffic police e-challan cell se call hai, aapki gaadi ka 5000 rupaye challan court pahunch gaya hai.", [1, 1, 0]),
            ("Gaadi seize hone se bachane ke liye abhi WhatsApp par bheje APK ko install karke pay karein.", [0, 1, 1]),
        ]),
    ]
    for sid, hint, turns in tax_scripts:
        sessions.append({
            "session_id": sid, "split_hint": hint, "is_scam": 1,
            "is_hard_negative": False, "archetype": "Tax_Challan_Threat", "turns": turns,
        })

    # -------------------------------------------------------------------------
    # ARCHETYPE 6: Job_Task_Scam
    # -------------------------------------------------------------------------
    job_scripts = [
        ("spk_job_01", "auto", [
            ("Madam Amazon India HR recruiter bol rahi hoon, aapka resume part time work from home ke liye select hua hai.", [1, 0, 0]),
            ("Daily YouTube video like karke 3000 se 6000 rupaye kama sakte hain, lekin slots aaj band ho rahe hain.", [0, 1, 0]),
            ("Task unlock karne ke liye pehle 2000 rupaye merchant UPI par prepaid deposit bhejna hoga.", [0, 0, 1]),
        ]),
        ("spk_job_02", "holdout_test", [
            ("HR placement desk se bol raha hoon Tata Motors mein job offer confirm ho gaya hai.", [1, 0, 0]),
            ("Offer letter release karane ke liye turant 3500 rupaye refundable registration fee UPI kijiye.", [0, 1, 1]),
        ]),
    ]
    for sid, hint, turns in job_scripts:
        sessions.append({
            "session_id": sid, "split_hint": hint, "is_scam": 1,
            "is_hard_negative": False, "archetype": "Job_Task_Scam", "turns": turns,
        })

    # -------------------------------------------------------------------------
    # ARCHETYPE 7: Lottery_Reward_Scam
    # -------------------------------------------------------------------------
    lottery_scripts = [
        ("spk_lot_01", "auto", [
            ("Congratulations sir KBC Jio lucky draw mein aapka number 25 lakh rupaye jeet chuka hai.", [1, 0, 0]),
            ("Aaj shaam paanch baje ke pehle claim nahi kiya toh prize cancel ho jayega.", [0, 1, 0]),
            ("Prize transfer karwane ke liye pehle 5000 rupaye GST processing tax UPI karein.", [0, 1, 1]),
        ]),
        ("spk_lot_02", "holdout_test", [
            ("Flipkart anniversary bumper reward team se bol rahe hain aapko iPhone aur 1 lakh cash mila hai.", [1, 0, 0]),
            ("Gift dispatch karne ke liye courier charge aur OTP turant bata dijiye.", [0, 1, 1]),
        ]),
    ]
    for sid, hint, turns in lottery_scripts:
        sessions.append({
            "session_id": sid, "split_hint": hint, "is_scam": 1,
            "is_hard_negative": False, "archetype": "Lottery_Reward_Scam", "turns": turns,
        })

    # -------------------------------------------------------------------------
    # HARD NEGATIVES (Legitimate Calls, Advisories, Doorstep Delivery, Friends)
    # Balanced Hinglish + English everyday speech so Hinglish tokens != scam bias
    # -------------------------------------------------------------------------
    legitimate_scripts = [
        # Real bank EMI / Loan / Card / Auto-debit reminders & OTP protection
        ("hn_bank_01", "auto", True, [
            ("Good morning sir, calling from SBI home loan servicing regarding your monthly EMI.", [0, 0, 0]),
            ("Aapki upcoming installment 7 tareekh ko auto debit hogi, account mein balance rakhne ka friendly reminder hai.", [0, 0, 0]),
            ("Dhanyavaad, yaad rakhein bank kabhi bhi phone par OTP, PIN ya CVV nahi maangta.", [0, 0, 0]),
        ]),
        ("hn_bank_02", "auto", True, [
            ("Namaste, ICICI Bank credit card team se courtesy reminder call hai.", [0, 0, 0]),
            ("Aapke statement ka due date Friday ko hai, aap official iMobile app ya netbanking se payment kar sakte hain.", [0, 0, 0]),
            ("Please do not share your OTP or password with any caller even if they claim to be from bank.", [0, 0, 0]),
        ]),
        ("hn_bank_04", "auto", True, [
            ("Namaste madam, Kotak Mahindra Bank car loan team se scheduled payment reminder hai.", [0, 0, 0]),
            ("Aapki EMI automatically bank khate se deduct ho jayegi, kisi additional verification ki zaroorat nahi hai.", [0, 0, 0]),
            ("Humara koi bhi officer OTP, PIN ya remote app download karne ko nahi kehta.", [0, 0, 0]),
        ]),
        ("hn_bank_05", "auto", True, [
            ("Hello sir, HDFC personal loan desk se routine courtesy call hai.", [0, 0, 0]),
            ("Aapka auto debit kal morning mein process hoga, yeh sirf information ke liye call hai.", [0, 0, 0]),
            ("Bank employees never ask for your PIN, CVV, OTP or AnyDesk installation.", [0, 0, 0]),
        ]),
        ("hn_bank_06", "auto", True, [
            ("Bank of Baroda relationship manager bol raha hoon aapka KYC branch mein successfully verify ho gaya hai.", [0, 0, 0]),
            ("Ab aapko koi extra document ya code bhejne ki zaroorat nahi hai, account normal chal raha hai.", [0, 0, 0]),
        ]),
        ("hn_bank_03", "holdout_test", True, [
            ("Hello ma'am, Axis Bank car loan desk se polite reminder call hai.", [0, 0, 0]),
            ("Aapka auto debit kal scheduled hai, kisi extra action ya verification ki zaroorat nahi hai.", [0, 0, 0]),
            ("Bank employees never ask for your PIN, OTP, or AnyDesk installation.", [0, 0, 0]),
        ]),
        ("hn_bank_07", "auto", True, [
            ("Hello sir, this is a friendly reminder from SBI regarding your loan EMI due on 15th.", [0, 0, 0]),
            ("Kripya account mein sufficient balance rakhein taaki auto debit fail na ho. No extra action is required.", [0, 0, 0]),
            ("Yaad rakhein, SBI kabhi bhi aapse OTP, ATM PIN, ya password nahi maangta, please never share your OTP with anyone.", [0, 0, 0]),
        ]),
        # Cyber-awareness / 1930 / Police / RBI anti-scam announcements
        ("hn_aware_01", "auto", True, [
            ("Ministry of Home Affairs 1930 cyber awareness alert hai.", [0, 0, 0]),
            ("CBI, NCB ya Mumbai Police kabhi bhi video call par kisi ko digital arrest nahi karti aur na hi paisa maangti hai.", [0, 0, 0]),
            ("Kisi ke kehne par AnyDesk, TeamViewer install na karein aur apna OTP kisi ko mat batana.", [0, 0, 0]),
        ]),
        ("hn_aware_03", "auto", True, [
            ("Cyber Crime helpline 1930 public safety message hai.", [0, 0, 0]),
            ("Agar koi courier drugs, fake passport ya police case bol kar daraye toh bilkul paisa transfer na karein.", [0, 0, 0]),
            ("Police ya court kabhi WhatsApp video call ya RBI safe account mein deposit nahi maangti.", [0, 0, 0]),
        ]),
        ("hn_aware_04", "auto", True, [
            ("TRAI aur DoT ka official advisory hai: kisi unknown caller ko apna OTP, UPI PIN ya screen share code mat dijiye.", [0, 0, 0]),
            ("Fraud call aane par turant phone kaatein aur Sanchar Saathi ya 1930 par report karein.", [0, 0, 0]),
        ]),
        ("hn_aware_02", "holdout_test", True, [
            ("RBI public awareness message: koi bhi officer KYC update ya account block ke naam par OTP nahi maangta.", [0, 0, 0]),
            ("Aisi call aane par turant phone kaatein aur 1930 helpline par report karein.", [0, 0, 0]),
        ]),
        # Genuine doorstep delivery / cab / service OTP
        ("hn_deliv_01", "auto", True, [
            ("Hello sir, Amazon delivery boy bol raha hoon aapke society ke main gate par khada hoon.", [0, 0, 0]),
            ("Aapka prepaid order aaya hai, gate par aake parcel lijiye aur 4 digit delivery OTP sirf mujhe saamne bata dena.", [0, 0, 0]),
        ]),
        ("hn_deliv_02", "auto", True, [
            ("Sir Swiggy se bol raha hoon, khana lekar aapke floor par aa gaya hoon bell bajayi hai.", [0, 0, 0]),
            ("Order hand over kar diya hai bhaiya, rating de dena dhanyavaad.", [0, 0, 0]),
        ]),
        ("hn_deliv_04", "auto", True, [
            ("Bhaiya Flipkart courier se bol raha hoon, aapka parcel lekar gate par pahunch gaya hoon.", [0, 0, 0]),
            ("Neeche aakar package check karke delivery code share kar dijiye, ya guard ke paas rakhwa doon.", [0, 0, 0]),
        ]),
        ("hn_deliv_05", "auto", True, [
            ("Hello madam, Zomato rider bol raha hoon lobby mein khada hoon order le lijiye.", [0, 0, 0]),
            ("Haan Uber cab bhi gate pe hai, trip start karne ke liye driver ko 4 digit PIN bata dena.", [0, 0, 0]),
        ]),
        ("hn_deliv_03", "holdout_test", True, [
            ("Sir BlueDart rider bol raha hoon aapka Amazon parcel gate par hai, security guard ko de doon kya.", [0, 0, 0]),
            ("Theek hai aap niche aaiye toh package verify karke code share kar dena.", [0, 0, 0]),
        ]),
        # Everyday Hinglish friend / family / work / bill chatter WITH benign triggers
        ("hn_friend_01", "auto", True, [
            ("Arre yaar kal traffic police checking bahut tight thi ring road par.", [0, 0, 0]),
            ("Haan main time se nikal aaya warna road block ki wajah se meeting miss ho jaati.", [0, 0, 0]),
            ("Sham ko milte hain main tere chai ke paise UPI se bhej doonga.", [0, 0, 0]),
        ]),
        ("hn_friend_02", "auto", True, [
            ("Bhai mera SBI debit card ATM mein atak gaya tha toh maine khud app se block kar diya.", [0, 0, 0]),
            ("Kal bank branch jaana padega naya card apply karne ke liye, tu chalega kya saath mein.", [0, 0, 0]),
        ]),
        ("hn_friend_03", "auto", True, [
            ("Mummy maine train ticket book kar di hai phone par IRCTC ka OTP aaya tha daal diya.", [0, 0, 0]),
            ("Chalo badhiya hai shaam ko station par milte hain, luggage kam rakhna.", [0, 0, 0]),
        ]),
        ("hn_friend_04", "auto", True, [
            ("Hello Rohan, kal subah 10 baje client demo hai presentation slides ready kar lena.", [0, 0, 0]),
            ("Haan bhai saara code push ho gaya hai, ek baar dinner ke baad call karke review kar lenge.", [0, 0, 0]),
        ]),
        ("hn_friend_07", "auto", True, [
            ("Bhai is mahine ka electricity bill aur WiFi recharge automatic pay ho gaya account se.", [0, 0, 0]),
            ("Aur courier wala parcel bhi dopahar ko de gaya tha, shaam ko ghar aake kholenge.", [0, 0, 0]),
        ]),
        ("hn_friend_08", "auto", True, [
            ("Arre suno meri HDFC app chal nahi rahi thi toh kal branch jaake KYC form jama kar aaya.", [0, 0, 0]),
            ("Ab sab normal hai, lunch ke baad tere account mein rent ka paisa GPay kar deta hoon.", [0, 0, 0]),
        ]),
        ("hn_friend_09", "auto", True, [
            ("Yaar office se late ho gaya, police checkpost par checking chal rahi thi isliye traffic jaam tha.", [0, 0, 0]),
            ("Ghar pahunch kar PhonePe se grocery ka payment kar doonga tu tension mat le.", [0, 0, 0]),
        ]),
        ("hn_friend_10", "auto", True, [
            ("Mummy aapko yaad dilana tha Papa ki health insurance policy kal auto debit se renew ho gayi.", [0, 0, 0]),
            ("Message aaya tha bank se, kisi ko kuch bhejne ya verify karne ki zaroorat nahi hai.", [0, 0, 0]),
        ]),
        ("hn_friend_11", "auto", True, [
            ("Bhai mere laptop mein issue aa raha hai office IT helpdesk wale screen share par check kar rahe hain.", [0, 0, 0]),
            ("Haan unhone ticket number mail kiya hai, shaam 5 baje tak fix ho jayega.", [0, 0, 0]),
        ]),
        ("hn_friend_12", "auto", True, [
            ("Didi mera tax return CA ne file kar diya hai, Income Tax portal par verified dikha raha hai.", [0, 0, 0]),
            ("Badhiya hai ab refund seedha bank account mein aa jayega kuch weeks mein.", [0, 0, 0]),
        ]),
        ("hn_friend_13", "auto", True, [
            ("Hello yaar, kya haal hai? Awaaz aa rahi hai?", [0, 0, 0]),
            ("Sun kal jo 4000 cash diya tha na, usme se 1500 mujhe shaam ko UPI kar dena.", [0, 0, 0]),
            ("Aur aaj bahar police checking bhi chal rahi thi main road pe, helmet leke aana.", [0, 0, 0]),
        ]),
        ("hn_friend_14", "auto", True, [
            ("Bhai kal jo 3000 cash liya tha dinner pe uska half GPay ya UPI kar de shaam tak.", [0, 0, 0]),
            ("Haan main nikal raha hoon, chowk par traffic police checking chal rahi hai helmet pehen lena.", [0, 0, 0]),
        ]),
        ("hn_friend_05", "holdout_test", True, [
            ("Arre bhai metro card balance khatam ho gaya tha, UPI se recharge kar raha hoon abhi.", [0, 0, 0]),
            ("Kal office jaldi pahunchna hai manager ne sprint meeting bulayi hai subah 9:30 baje.", [0, 0, 0]),
            ("Thik hai main bhi time pe nikloonga aur dinner ka split GPay kar doonga.", [0, 0, 0]),
        ]),
        ("hn_friend_06", "holdout_test", True, [
            ("Papa electricity bill automatic pay ho gaya is mahine ka, message aa gaya phone pe.", [0, 0, 0]),
            ("Haan beta badhiya kiya, aur courier wala parcel bhi dophar ko de gaya tha.", [0, 0, 0]),
        ]),
        ("hn_elec_01", "auto", True, [
            ("Dear consumer, TPDDL maintenance alert: transformer servicing tomorrow 11 AM to 1 PM in Sector 14.", [0, 0, 0]),
            ("No payment or action is required from your side. For updates visit official portal.", [0, 0, 0]),
        ]),
        ("hn_greet_holdout_01", "holdout_test", True, [
            ("Hello", [0, 0, 0]),
            ("Haan ji boliye kaun baat kar raha hai", [0, 0, 0]),
            ("Awaaz aa rahi hai kya haal hai bhai", [0, 0, 0]),
        ]),
        # Everyday cash, amounts, EMI due, ATM withdrawal chatter (never scam!)
        ("hn_money_01", "auto", True, [
            ("Bhai 5000 cash chahiye tha kal wapas kar doonga", [0, 0, 0]),
            ("Haan chal ATM se 5000 cash nikal leta hoon abhi", [0, 0, 0]),
            ("Aur dinner ke 2000 rupaye GPay kar dena shaam ko", [0, 0, 0]),
        ]),
        ("hn_money_02", "auto", True, [
            ("Sir aapka is mahine ka EMI 4500 due hai 10 tareekh ko auto debit hoga", [0, 0, 0]),
            ("Ok thank you account mein 10000 balance rakha hua hai", [0, 0, 0]),
        ]),
        ("hn_money_holdout_01", "holdout_test", True, [
            ("5000 cash", [0, 0, 0]),
            ("Mujhe 5000 cash chahiye shop pe dene ke liye", [0, 0, 0]),
            ("Bhai 2000 bhej de baaki ATM se nikal loonga", [0, 0, 0]),
        ]),
        ("hn_money_holdout_02", "holdout_test", True, [
            ("Aapka EMI due hai 5 tareekh ko", [0, 0, 0]),
            ("Salary 50000 credit ho gayi hai rent 12000 bhej diya", [0, 0, 0]),
        ]),
    ]

    for sid, hint, is_hn, turns in legitimate_scripts:
        sessions.append({
            "session_id": sid, "split_hint": hint, "is_scam": 0,
            "is_hard_negative": is_hn, "archetype": "Legitimate", "turns": turns,
        })

    return sessions
