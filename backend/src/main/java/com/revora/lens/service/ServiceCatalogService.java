package com.revora.lens.service;

import com.revora.lens.config.RevoraProperties;
import com.revora.lens.dto.ServiceItem;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class ServiceCatalogService {

    private final List<ServiceItem> catalog;
    private final Map<String, ServiceItem> bySlug;

    public ServiceCatalogService(RevoraProperties properties) {
        String baseUrl = normalizeBaseUrl(properties.siteBaseUrl());
        this.catalog = buildCatalog(baseUrl);
        this.bySlug = this.catalog.stream()
                .collect(Collectors.toMap(ServiceItem::slug, Function.identity()));
    }

    public List<ServiceItem> getAllServices() {
        return catalog;
    }

    public Optional<ServiceItem> findBySlug(String slug) {
        if (slug == null || slug.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(bySlug.get(slug.trim().toLowerCase()));
    }

    public record ScoredMatch(ServiceItem service, int score) {
    }

    /**
     * Matches free-text descriptions to the highest-scoring Revora service without guessing a default.
     */
    public Optional<ServiceItem> matchFromText(String text) {
        List<ScoredMatch> matches = rankTextMatches(text);
        return matches.isEmpty() ? Optional.empty() : Optional.of(matches.get(0).service());
    }

    public List<ScoredMatch> rankTextMatches(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String normalized = text.toLowerCase();

        return catalog.stream()
                .map(item -> new ScoredMatch(item, scoreItem(item, normalized)))
                .filter(m -> m.score() > 0)
                .sorted(Comparator.comparingInt(ScoredMatch::score).reversed())
                .toList();
    }

    private int scoreItem(ServiceItem item, String normalized) {
        int score = 0;
        if (containsWholeTerm(normalized, item.slug().replace("-", " "))
                || containsWholeTerm(normalized, item.name().toLowerCase())) {
            score += 6;
        }
        for (String keyword : item.keywords()) {
            String kw = keyword.toLowerCase();
            if (containsWholeTerm(normalized, kw)) {
                score += kw.contains(" ") ? 4 : 2;
            }
        }
        return score;
    }

    private boolean containsWholeTerm(String text, String term) {
        Pattern p = Pattern.compile("(?<!\\w)" + Pattern.quote(term) + "(?!\\w)");
        return p.matcher(text).find();
    }

    private String normalizeBaseUrl(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            return "https://www.therevora.in";
        }
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    private List<ServiceItem> buildCatalog(String baseUrl) {
        return List.of(
                new ServiceItem(
                        "srv-plumbing",
                        "plumbing",
                        "Plumbing & Leak Repair",
                        "FIX",
                        "Leaking pipes, dripping taps, clogged drains & basin fittings",
                        "Background-verified Revora technicians for tap/faucet repair, sink and P-trap leaks, angle valve replacement, flush tanks, and bathroom pipework.",
                        299,
                        "45 - 90 mins",
                        "/services/plumbing",
                        baseUrl + "/services?group=FIX&category=PLUMBING",
                        List.of("plumber", "plumbing", "pipe", "leak", "leaking", "tap", "faucet", "sink", "basin", "drain", "clog", "water", "drip", "dripping", "valve", "flush", "toilet", "p-trap", "geyser pipe", "showerhead", "moisture"),
                        List.of("Leaking under-sink pipe or P-trap", "Dripping bathroom or kitchen faucet", "Blocked wash basin drain", "Toilet flush tank running continuously"),
                        List.of("15-point fixture leak inspection", "Washer/cartridge & seal check", "Clean workspace post-repair", "30-day Revora workmanship warranty")
                ),
                new ServiceItem(
                        "srv-electrical",
                        "electrical",
                        "Electrical Repairs & Fixtures",
                        "FIX",
                        "Switches, burnt sockets, MCB trips, ceiling fans & lighting",
                        "Certified electricians for spark/burnt sockets, loose switchboards, ceiling fan installation, LED fixture mounting, and inverter/MCB diagnostics.",
                        249,
                        "30 - 75 mins",
                        "/services/electrical",
                        baseUrl + "/services?group=FIX&category=ELECTRICAL",
                        List.of("electric", "electrical", "electrician", "switch", "socket", "outlet", "wire", "wiring", "burn", "burnt", "spark", "fan", "light", "bulb", "led", "mcb", "breaker", "fuse", "short", "plug", "dimmer"),
                        List.of("Burnt or sparking wall socket", "Loose modular switchboard", "Ceiling fan wobbling or capacitor failure", "Frequent MCB tripping"),
                        List.of("Voltage & earthing safety check", "Switchboard & wiring terminal tightening", "30-day Revora service guarantee")
                ),
                new ServiceItem(
                        "srv-ac-care",
                        "ac-care",
                        "AC Care & Power-Jet Service",
                        "FIX",
                        "AC water leakage, low cooling, foam-jet cleaning & coil care",
                        "Complete split and window AC care including power-jet coil wash, drain line flushing to stop indoor water dripping, filter sanitization, and cooling diagnostics.",
                        599,
                        "60 - 90 mins",
                        "/services/ac-care",
                        baseUrl + "/services?group=FIX&category=AC",
                        List.of("ac", "ac service", "air conditioner", "air conditioning", "aircon", "split ac", "window ac", "cooling", "thermostat", "condenser", "coil", "vent", "ac drip", "ac leak", "ice", "frost"),
                        List.of("Water dripping from indoor AC unit", "Weak airflow or dusty evaporator coils", "Musty smell from AC vents", "Frost build-up on copper pipes"),
                        List.of("Waterproof jacket power-jet wash", "Drain pipe pressure clearing", "Cooling & airflow pressure test", "Anti-bacterial filter rinse")
                ),
                new ServiceItem(
                        "srv-carpentry",
                        "carpentry",
                        "Carpentry & Hardware Fix",
                        "FIX",
                        "Broken hinges, sagging cabinet doors, locks & wall mounting",
                        "Precision carpentry for kitchen cabinet hinges, misaligned doors, wooden swelling, curtain rods, door locks, and shelf/mirror installations.",
                        299,
                        "45 - 90 mins",
                        "/services/carpentry",
                        baseUrl + "/services?group=FIX&category=CARPENTRY",
                        List.of("wood", "wooden", "door", "hinge", "cabinet", "cupboard", "wardrobe", "drawer", "lock", "handle", "latch", "shelf", "curtain", "carpenter", "crack", "furniture", "knob"),
                        List.of("Broken or loose kitchen cabinet hinge", "Door not latching or scraping floor", "Broken drawer channel or handle", "Loose curtain rod bracket"),
                        List.of("Precision hinge/channel alignment", "Hardware tightening & lubrication", "Dust-free cleanup after drilling")
                ),
                new ServiceItem(
                        "srv-appliances",
                        "home-appliances",
                        "Home Appliance Repair",
                        "FIX",
                        "Washing machines, geysers, RO purifiers, chimneys & microwaves",
                        "Diagnostic and repair visits for front/top-load washing machines, water heaters/geysers, RO water purifiers, kitchen chimneys, and TV mounting.",
                        349,
                        "60 - 90 mins",
                        "/services/home-appliances",
                        baseUrl + "/services?group=FIX&category=APPLIANCES",
                        List.of("appliance", "washing machine", "washer", "fridge", "refrigerator", "geyser", "water heater", "ro", "purifier", "microwave", "chimney", "hob", "stove", "dishwasher", "tv"),
                        List.of("Washing machine error code or drain issue", "Geyser not heating or tripping", "Kitchen chimney heavy grease/suction drop", "RO purifier leaking or slow flow"),
                        List.of("Multi-point appliance diagnostic", "Genuine spare parts estimate before fix", "Post-repair load & safety test")
                ),
                new ServiceItem(
                        "srv-bathroom-care",
                        "bathroom-care",
                        "Bathroom Care & Descaling",
                        "CLEAN",
                        "Hard-water stains, tile grout, glass scaling & deep sanitization",
                        "Scheduled deep bathroom cleaning and hard-water descaling for glass shower partitions, chrome taps, tile grout, exhaust fans, and commodes.",
                        499,
                        "60 - 90 mins",
                        "/services/bathroom-care",
                        baseUrl + "/services?group=CLEAN",
                        List.of("bathroom", "stain", "stains", "hard water", "scale", "scaling", "limescale", "grout", "tile", "tiles", "shower", "glass", "soap scum", "yellow", "toilet stain", "rust", "washroom"),
                        List.of("White hard-water limescale on shower glass & taps", "Darkened or stained bathroom tile grout", "Rust or yellow rings in basin/commode", "Soap scum build-up on tiles"),
                        List.of("Non-acidic chrome-safe descaling", "Shower glass & mirror polishing", "Steam/scrub tile grout sanitization")
                ),
                new ServiceItem(
                        "srv-deep-cleaning",
                        "deep-cleaning",
                        "Deep Cleaning (Home, Kitchen & Sofa)",
                        "CLEAN",
                        "Stubborn grease stains, damp spots, kitchen oil & upholstery",
                        "Comprehensive home, kitchen, sofa, and mattress deep cleaning using eco-safe agents to remove grease, food stains, dust mites, and surface grime.",
                        999,
                        "2 - 4 hours",
                        "/services/deep-cleaning",
                        baseUrl + "/services?group=CLEAN",
                        List.of("clean", "cleaning", "stain", "grease", "oil", "kitchen", "sofa", "couch", "mattress", "carpet", "wall stain", "dirty", "dust", "grime", "spot", "spilled"),
                        List.of("Heavy oil/grease on kitchen backsplash or cabinets", "Coffee/food stain on fabric sofa or mattress", "Wall or floor discoloration & grime", "Post-renovation dust accumulation"),
                        List.of("Eco-safe stain extraction", "HEPA vacuuming & sanitization", "Kitchen cabinet & backsplash degreasing")
                ),
                new ServiceItem(
                        "srv-revora-shield",
                        "revora-shield",
                        "Revora Shield (Preventive & Damp Check)",
                        "CARE",
                        "Wall dampness, mold patches, seepage & preventive home audit",
                        "Preventive visual inspection covering wall dampness, seepage indicators, mold/mildew patches, accessible plumbing joints, and shower-glass sealing.",
                        699,
                        "60 mins",
                        "/services/revora-shield",
                        baseUrl + "/care-plans/shield",
                        List.of("mold", "mould", "damp", "dampness", "seepage", "peeling", "paint", "ceiling", "moisture", "crack", "wall", "mildew", "fungus", "bubbling", "water damage"),
                        List.of("Damp patch or bubbling paint on wall/ceiling", "Black mold or mildew near bathroom/window", "Early seepage signs around window frames", "Preventive inspection for newly moved-in flat"),
                        List.of("Moisture & seepage source assessment", "Fixture & sealant vulnerability report", "Prioritized fix plan with Revora credits")
                ),
                new ServiceItem(
                        "srv-tech-care",
                        "tech-care",
                        "Tech Care & Smart Home Setup",
                        "CARE",
                        "Wi-Fi routers, mesh setup, smart locks, CCTV & laptop diagnostics",
                        "Scheduled in-home tech diagnostics, Wi-Fi dead-zone optimization, smart doorbell/camera setup, TV/soundbar cabling, and device cleaning.",
                        449,
                        "45 - 75 mins",
                        "/services/tech-care",
                        baseUrl + "/care-plans/tech-care",
                        List.of("wifi", "wi-fi", "router", "modem", "internet", "cable", "ethernet", "camera", "cctv", "smart lock", "smart", "laptop", "pc", "printer", "network", "hdmi", "tech"),
                        List.of("Messy TV/router cables or blinking red router light", "Smart doorbell or CCTV camera offline", "Printer or home mesh Wi-Fi setup issue"),
                        List.of("Network signal & speed mapping", "Clean cable management", "Smart device pairing & security check")
                ),
                new ServiceItem(
                        "srv-aqua-care",
                        "aqua-care",
                        "Aqua Care (Aquarium Maintenance)",
                        "CARE",
                        "Cloudy tank water, algae build-up, filter cleaning & aquascape care",
                        "Specialist freshwater and planted aquarium care: algae glass scraping, water-parameter check, filter media rinse, and safe partial water changes.",
                        699,
                        "60 mins",
                        "/services/aqua-care",
                        baseUrl + "/care-plans/aqua-care",
                        List.of("aquarium", "fish", "tank", "algae", "cloudy water", "filter", "pump", "aquascape", "coral", "fish tank"),
                        List.of("Green algae coating aquarium glass", "Cloudy fish tank water or noisy filter", "Routine bi-weekly tank conditioning"),
                        List.of("Water pH & ammonia check", "Algae scrub & gravel vacuuming", "Safe dechlorinated water top-up")
                ),
                new ServiceItem(
                        "srv-revora-trust",
                        "revora-trust",
                        "Revora Trust (Vacant Home Care)",
                        "CARE",
                        "NRI & absentee landlord monthly inspections & live video walkthroughs",
                        "Dedicated property oversight for vacant apartments and villas, featuring monthly leak/mold checks, airing out, and private live video walkthroughs.",
                        1499,
                        "Monthly Plan",
                        "/services/revora-trust",
                        baseUrl + "/revora-trust",
                        List.of("vacant", "empty", "nri", "landlord", "property", "apartment", "balcony", "pigeon", "inspection", "oversight"),
                        List.of("Vacant apartment maintenance & leak monitoring", "Balcony dust/pigeon check while away", "Monthly live video walkthrough for owners"),
                        List.of("Monthly visual leak, mold & lock audit", "Live 1-on-1 video walkthrough", "Digital Home Passport condition log")
                ),
                new ServiceItem(
                        "srv-pet-care",
                        "pet-care",
                        "Pet Care & At-Home Grooming",
                        "CARE",
                        "Dog bath, dog hair cutting, nail trim, coat brushing & cat grooming",
                        "At-home hygienic pet grooming for dogs and cats: bathing, blow-dry brushing, hygiene trim, hair cutting, and paw/nail care.",
                        1199,
                        "60 - 90 mins",
                        "/services/pet-care",
                        baseUrl + "/care-plans/pet-care",
                        List.of("pet", "dog", "puppy", "cat", "kitten", "grooming", "haircut", "hair cutting", "hair trim", "dog bath", "dog grooming", "fur", "paw", "nail trim", "shedding", "animal"),
                        List.of("Dog bath + hair cutting at home", "Matted fur brushing & hygiene trim", "Cat grooming inquiry", "Dog nail & paw pad care"),
                        List.of("Breed-appropriate gentle bath & blow-dry", "Hair cutting & hygiene trim", "Ear wipe & paw/nail care")
                ),
                new ServiceItem(
                        "srv-senior-safety",
                        "senior-safety",
                        "Senior Safety & Home Retrofitting",
                        "CARE",
                        "Bathroom grab-bars, anti-slip flooring & fall-prevention retrofits",
                        "Safety assessments and elder-friendly home retrofitting including heavy-duty stainless grab-bar installation, anti-slip bathroom strips, and handrail reinforcement.",
                        799,
                        "60 - 90 mins",
                        "/services/senior-safety",
                        baseUrl + "/care-plans/senior-safety",
                        List.of("senior", "elderly", "grab bar", "handrail", "anti-slip", "slippery", "fall safety", "ramp", "retrofit", "wheelchair"),
                        List.of("Slippery bathroom floor for elders", "Grab-bar installation near shower/commode", "Loose staircase handrail"),
                        List.of("Room-by-room fall hazard audit", "Concealed-mount stainless grab-bar fitting", "Anti-slip step & tile treatment")
                ),
                new ServiceItem(
                        "srv-child-safety",
                        "child-safety",
                        "Child Safety & Home Proofing",
                        "CARE",
                        "Window safety locks, balcony nets, corner guards & socket covers",
                        "Child-proofing installations including balcony safety latches, cabinet child locks, soft corner cushions, and tamper-resistant electrical socket covers.",
                        699,
                        "60 - 90 mins",
                        "/services/child-safety",
                        baseUrl + "/care-plans/child-safety",
                        List.of("child safety", "baby proofing", "child proof", "window lock", "balcony net", "corner guard", "socket cover", "toddler"),
                        List.of("Unsecured balcony/window latches", "Sharp furniture corners & open sockets"),
                        List.of("Child hazard room walkthrough", "Window/cabinet lock & corner guard fitting")
                ),
                new ServiceItem(
                        "srv-home-passport",
                        "home-passport",
                        "Home Passport (Home Asset Log)",
                        "CARE",
                        "One-time inspection & digital record of home appliances and fixtures",
                        "Structured documentation visit mapping serial numbers, warranties, electrical panels, plumbing valves, and upcoming service schedules for your flat or villa.",
                        999,
                        "90 mins",
                        "/services/home-passport",
                        baseUrl + "/home-passport",
                        List.of("home passport", "documentation", "appliance record", "home audit", "inventory", "warranty log"),
                        List.of("New apartment handover documentation", "Organizing appliance models & service history"),
                        List.of("Complete fixture & appliance catalog", "Shutoff valve & MCB circuit labeling", "Preventive maintenance calendar")
                ),
                new ServiceItem(
                        "srv-home-care-plans",
                        "home-care-plans",
                        "Home Care Lite & Plus Plans",
                        "CARE",
                        "Scheduled monthly minor home maintenance visits (1 or 2 visits/month)",
                        "Recurring monthly upkeep covering minor plumbing, electrical, and carpentry touch-ups in one planned visit (Lite: 1 visit/mo from ₹549; Plus: 2 visits/mo from ₹999).",
                        549,
                        "Monthly Plan",
                        "/services/home-care-plans",
                        baseUrl + "/home-care",
                        List.of("home care", "home care lite", "home care plus", "monthly plan", "maintenance plan", "subscription"),
                        List.of("Multiple small fixes every month", "Ongoing apartment upkeep without repeated bookings"),
                        List.of("1–2 scheduled 60-min visits/month", "Covers minor plumbing, electrical & hardware tweaks", "Priority care coordinator")
                )
        );
    }
}
