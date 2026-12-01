package org.adnan.travner.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.adnan.travner.entry.*;
import org.adnan.travner.repository.*;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * Demo content so a fresh deployment does not look empty: five Bangladeshi
 * travellers with posts (with photos and comments), itineraries, local
 * guides, travel buddy trips, marketplace products and chats.
 *
 * Controlled by DEMO_CONTENT_ENABLED (on by default locally, off in prod).
 * It runs once: if the first demo account exists, nothing happens. It only
 * ever uses its own demo accounts, never real users. Without
 * DEMO_CONTENT_PASSWORD the demo accounts get a random password, so nobody
 * can sign in as them; locally they default to "password123".
 */
@Component
@Profile("!test")
@RequiredArgsConstructor
@Slf4j
public class DataSeeder implements CommandLineRunner {

    private final UserRepository userRepository;
    private final PostRepository postRepository;
    private final CommentRepository commentRepository;
    private final ChatConversationRepository chatConversationRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final ItineraryRepository itineraryRepository;
    private final LocalGuideRepository localGuideRepository;
    private final TravelBuddyRepository travelBuddyRepository;
    private final ProductRepository productRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.demo-content.enabled:false}")
    private boolean enabled;

    @Value("${app.demo-content.password:}")
    private String demoPassword;

    @Value("${app.frontend-url:http://localhost:4200}")
    private String frontendUrl;

    private record DemoUser(String userName, String firstName, String lastName, String location, String bio,
                            int daysAgo) {
    }

    private static final List<DemoUser> DEMO_USERS = List.of(
            new DemoUser("rafi_hasan", "Rafi", "Hasan", "Dhaka",
                    "Weekend trips out of Dhaka, mostly by train", 30),
            new DemoUser("nusrat_jahan", "Nusrat", "Jahan", "Khulna",
                    "Photographs rivers and boats; slow travel by launch", 25),
            new DemoUser("tanvir_ahmed", "Tanvir", "Ahmed", "Chattogram",
                    "Hill tracts on a budget: Bandarban, Sajek, Rangamati", 20),
            new DemoUser("farzana_akter", "Farzana", "Akter", "Sylhet",
                    "Tea estates, haor season and the rest of Sylhet division", 15),
            new DemoUser("arif_rahman", "Arif", "Rahman", "Old Dhaka",
                    "Eats my way around Old Dhaka and writes it down", 10));

    @Override
    public void run(String... args) {
        if (!enabled) {
            return;
        }
        try {
            if (userRepository.findByuserName(DEMO_USERS.get(0).userName()) != null) {
                log.info("Demo content already present. Skipping seeding.");
                return;
            }
        } catch (RuntimeException e) {
            log.warn("MongoDB not available. Skipping demo content: {}", e.getMessage());
            return;
        }

        log.info("Seeding demo content...");
        try {
            List<UserEntry> users = seedUsers();
            seedPosts(users);
            seedChats(users);
            seedItineraries(users);
            seedLocalGuides(users);
            seedTravelBuddies(users);
            seedProducts(users);
            log.info("Demo content seeded");
        } catch (RuntimeException e) {
            // Demo content is never worth a failed start; the app runs without it.
            log.error("Demo content seeding failed; continuing without it", e);
        }
    }

    private List<UserEntry> seedUsers() {
        boolean randomPassword = demoPassword == null || demoPassword.isBlank();
        List<UserEntry> users = new ArrayList<>();
        for (DemoUser demo : DEMO_USERS) {
            String password = randomPassword ? randomSecret() : demoPassword;
            users.add(UserEntry.builder()
                    .userName(demo.userName())
                    .password(passwordEncoder.encode(password))
                    .email(demo.userName().replace('_', '.') + "@example.com")
                    .firstName(demo.firstName())
                    .lastName(demo.lastName())
                    .bio(demo.bio())
                    .location(demo.location())
                    .roles(List.of("USER"))
                    .active(true)
                    .emailVerified(true)
                    .createdAt(LocalDateTime.now().minusDays(demo.daysAgo()))
                    .build());
        }
        List<UserEntry> saved = userRepository.saveAll(users);
        log.info("Seeded {} demo users{}", saved.size(),
                randomPassword ? " (random passwords; nobody can sign in as them)" : "");
        return saved;
    }

    private static String randomSecret() {
        byte[] bytes = new byte[24];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** Destination photos ship with the frontend, so posts get real images without uploads. */
    private String photo(String name) {
        String base = frontendUrl.endsWith("/") ? frontendUrl.substring(0, frontendUrl.length() - 1) : frontendUrl;
        return base + "/assets/images/destinations/" + name + ".webp";
    }

    private void seedPosts(List<UserEntry> users) {
        LocalDateTime now = LocalDateTime.now();
        List<PostEntry> posts = postRepository.saveAll(List.of(
                post(users.get(0), "Sunrise over the fishing boats at Cox's Bazar",
                        "Got to Laboni Point before six and had the beach almost to myself. The painted boats come in "
                                + "with the tide around 7, and the fish market behind them opens right after. Worth the early alarm.",
                        "Cox's Bazar, Chattogram", "coxs-bazar", List.of("coxs-bazar", "beach", "sunrise", "photography"),
                        15, 1, now.minusDays(5)),
                post(users.get(1), "Two days in the Sundarbans by launch",
                        "Booked a two-night launch from Khulna. We saw spotted deer at Kotka and heard (never saw) a "
                                + "tiger near Kochikhali. Bring mosquito repellent and a power bank, there is no charging after dark.",
                        "Sundarbans, Khulna", "sundarbans", List.of("sundarbans", "mangrove", "wildlife", "boat-trip"),
                        23, 0, now.minusDays(3)),
                post(users.get(3), "Tea garden walk in Sreemangal on a budget",
                        "Stayed at a guesthouse for 1,200 BDT a night and walked the Lawachara trail in the morning. "
                                + "Seven-layer tea at Nilkantha is a must. The whole weekend cost under 5,000 BDT including the train from Dhaka.",
                        "Sreemangal, Sylhet", "sylhet", List.of("sylhet", "tea-garden", "budget-travel", "trekking"),
                        45, 2, now.minusDays(1)),
                post(users.get(2), "Clouds at Nilgiri, Bandarban",
                        "Took the jeep from Bandarban town at dawn and reached Nilgiri above the clouds. Plan for the "
                                + "army checkpoint and carry your NID. The road is rough after rain, so go in winter if you can.",
                        "Bandarban, Chattogram", "bandarban", List.of("bandarban", "hills", "clouds", "road-trip"),
                        12, 0, now.minusHours(20)),
                post(users.get(4), "Old Dhaka food walk: Nazira Bazar to Chawkbazar",
                        "Started with haji biryani at noon, then bakarkhani, lassi at Beauty and kebabs in the evening. "
                                + "Go on a weekday afternoon and take a rickshaw between stops, the lanes are too tight for anything else.",
                        "Old Dhaka, Dhaka", "dhaka", List.of("dhaka", "food", "street-food", "old-dhaka"),
                        18, 1, now.minusHours(6)),
                post(users.get(0), "Saint Martin's in the off season",
                        "Went in late February when the crowds had thinned. The ship from Teknaf takes about three hours. "
                                + "Rent a bicycle to reach Chera Dwip at low tide, and book the return ship before you go.",
                        "Saint Martin's Island, Cox's Bazar", "st-martins", List.of("st-martins", "island", "beach", "ship"),
                        9, 0, now.minusHours(2))));

        String[][] comments = {
                {"1", "Laboni at sunrise is the best time, agreed. Did you try the dried fish market too?"},
                {"3", "Saving this. How far ahead did you book the launch?"},
                {"0", "Three weeks ahead in peak season. Off season a few days is enough."},
                {"4", "Nilkantha is worth the queue. Did you try the eight-layer one?"},
                {"0", "Carrying the NID tip is gold, they turned someone back on our jeep."},
                {"2", "Beauty lassi first thing, then the biryani. That's the order."},
                {"1", "Chera Dwip by bicycle sounds perfect, adding it to my list."},
        };
        int[] commentPost = {0, 1, 1, 2, 3, 4, 5};
        for (int i = 0; i < comments.length; i++) {
            PostEntry post = posts.get(commentPost[i]);
            CommentEntry comment = commentRepository.save(CommentEntry.builder()
                    .content(comments[i][1])
                    .author(users.get(Integer.parseInt(comments[i][0])))
                    .postId(post.getId())
                    .createdAt(post.getCreatedAt().plusHours(1 + i))
                    .upvotes(i % 3)
                    .build());
            post.getComments().add(comment.getId());
        }
        postRepository.saveAll(posts);
        log.info("Seeded {} posts and {} comments", posts.size(), comments.length);
    }

    private PostEntry post(UserEntry author, String title, String content, String location, String photo,
                           List<String> tags, int upvotes, int downvotes, LocalDateTime createdAt) {
        return PostEntry.builder()
                .title(title)
                .content(content)
                .location(location)
                .mediaUrls(new ArrayList<>(List.of(photo(photo))))
                .author(author)
                .tags(tags)
                .upvotes(upvotes)
                .downvotes(downvotes)
                .published(true)
                .createdAt(createdAt)
                .updatedAt(createdAt)
                .build();
    }

    private void seedChats(List<UserEntry> users) {
        LocalDateTime now = LocalDateTime.now();
        conversation("Sylhet trip planning", "GROUP", List.of(users.get(0), users.get(1), users.get(3)), now.minusDays(10),
                new String[][] {
                        {"0", "Is anyone taking the Parabat Express to Sreemangal on the 15th?"},
                        {"1", "Yes, booked snigdha seats. Leaving Kamalapur at 6:40."},
                        {"2", "I can meet you at the station there and take you to the guesthouse."},
                        {"0", "Perfect. Lawachara is best early, so let's do the forest walk on the second morning."},
                }, now.minusHours(12));
        conversation(null, "DIRECT", List.of(users.get(0), users.get(2)), now.minusDays(5),
                new String[][] {
                        {"0", "Saw your Nilgiri post. Is December a good time for Bandarban?"},
                        {"1", "December to February is ideal. Clear mornings and the roads are dry."},
                        {"0", "Great, thinking of the second week. Any jeep driver you'd recommend?"},
                        {"1", "I'll send you a number. Book a day ahead, they fill up on weekends."},
                }, now.minusHours(3));
        conversation(null, "DIRECT", List.of(users.get(4), users.get(1)), now.minusDays(2),
                new String[][] {
                        {"0", "Doing a food walk on Friday afternoon if you're in Dhaka."},
                        {"1", "I'm back Thursday, count me in."},
                }, now.minusDays(1));
        log.info("Seeded 3 conversations");
    }

    private void conversation(String title, String type, List<UserEntry> members, LocalDateTime createdAt,
                              String[][] lines, LocalDateTime lastAt) {
        List<String> memberIds = members.stream().map(u -> u.getId().toHexString()).toList();
        ChatConversation conversation = chatConversationRepository.save(ChatConversation.builder()
                .title(title)
                .type(type)
                .participantIds(memberIds)
                .createdAt(createdAt)
                .updatedAt(lastAt)
                .lastMessage(lines[lines.length - 1][1])
                .lastMessageAt(lastAt)
                .isActive(true)
                .build());

        List<ChatMessage> messages = new ArrayList<>();
        for (int i = 0; i < lines.length; i++) {
            UserEntry sender = members.get(Integer.parseInt(lines[i][0]));
            LocalDateTime at = lastAt.minusMinutes(25L * (lines.length - 1 - i));
            messages.add(ChatMessage.builder()
                    .conversationId(conversation.getId())
                    .senderId(sender.getId().toHexString())
                    .senderUsername(sender.getUserName())
                    .content(lines[i][1])
                    .messageType("TEXT")
                    .status("READ")
                    .readBy(memberIds)
                    .createdAt(at)
                    .updatedAt(at)
                    .build());
        }
        chatMessageRepository.saveAll(messages);
    }

    private void seedItineraries(List<UserEntry> users) {
        LocalDateTime sylhetStart = LocalDateTime.now().plusDays(20).withHour(0).withMinute(0).withSecond(0).withNano(0);
        LocalDateTime sundarbansStart = LocalDateTime.now().plusDays(40).withHour(0).withMinute(0).withSecond(0).withNano(0);

        List<ItineraryEntry> itineraries = List.of(
            ItineraryEntry.builder()
                .title("Sreemangal tea country in 3 days")
                .description("Train from Dhaka, two nights near Lawachara, tea estates by rickshaw and seven-layer tea before heading back.")
                .destination("Sreemangal")
                .destinationCountry("Bangladesh")
                .destinationCity("Sreemangal")
                .startDate(sylhetStart)
                .endDate(sylhetStart.plusDays(2).withHour(23))
                .estimatedBudget(9500)
                .currency("BDT")
                .author(users.get(3))
                .tags(List.of("tea", "forest", "train"))
                .items(List.of(
                    item("Parabat Express to Sreemangal", "Kamalapur station", "transport", sylhetStart.withHour(6).withMinute(40), sylhetStart.withHour(11).withMinute(30), 500, "Book snigdha class a week ahead"),
                    item("Check in near Lawachara", "Radhanagar", "accommodation", sylhetStart.withHour(13), sylhetStart.withHour(14), 3500, null),
                    item("Lawachara forest walk", "Lawachara National Park", "activity", sylhetStart.plusDays(1).withHour(7), sylhetStart.plusDays(1).withHour(10), 300, "Go early to hear the hoolock gibbons"),
                    item("Seven-layer tea at Nilkantha", "Ramnagar", "food", sylhetStart.plusDays(1).withHour(16), sylhetStart.plusDays(1).withHour(17), 100, null),
                    item("Train back to Dhaka", "Sreemangal station", "transport", sylhetStart.plusDays(2).withHour(15), sylhetStart.plusDays(2).withHour(20), 500, null)))
                .isPublic(true)
                .isTemplate(true)
                .createdAt(LocalDateTime.now().minusDays(5))
                .build(),

            ItineraryEntry.builder()
                .title("Sundarbans by launch, 3 days")
                .description("Leave from Mongla with a licensed tour operator: Karamjal, Kotka beach and the creeks at dawn.")
                .destination("Sundarbans")
                .destinationCountry("Bangladesh")
                .destinationCity("Mongla")
                .startDate(sundarbansStart)
                .endDate(sundarbansStart.plusDays(2).withHour(23))
                .estimatedBudget(18000)
                .currency("BDT")
                .author(users.get(1))
                .tags(List.of("mangrove", "river", "wildlife"))
                .items(List.of(
                    item("Board the launch at Mongla", "Mongla ghat", "transport", sundarbansStart.withHour(8), sundarbansStart.withHour(9), 15000, "Package includes meals and forest permits"),
                    item("Karamjal wildlife centre", "Karamjal", "sightseeing", sundarbansStart.withHour(11), sundarbansStart.withHour(13), 0, null),
                    item("Dawn boat ride in the creeks", "Kotka", "activity", sundarbansStart.plusDays(1).withHour(5).withMinute(30), sundarbansStart.plusDays(1).withHour(8), 0, "Keep quiet; deer and kingfishers come to the banks"),
                    item("Kotka beach walk", "Kotka", "activity", sundarbansStart.plusDays(1).withHour(15), sundarbansStart.plusDays(1).withHour(17), 0, null)))
                .isPublic(true)
                .createdAt(LocalDateTime.now().minusDays(3))
                .build()
        );

        itineraryRepository.saveAll(itineraries);
        log.info("Seeded {} itineraries", itineraries.size());
    }

    private static ItineraryEntry.ItineraryItem item(String title, String location, String category,
                                                     LocalDateTime start, LocalDateTime end, int cost, String notes) {
        return ItineraryEntry.ItineraryItem.builder()
            .title(title)
            .location(location)
            .category(category)
            .startTime(start)
            .endTime(end)
            .estimatedCost(cost)
            .currency("BDT")
            .notes(notes)
            .build();
    }

    private void seedLocalGuides(List<UserEntry> users) {
        List<LocalGuideEntry> guides = List.of(
            LocalGuideEntry.builder()
                .user(users.get(4))
                .location("Old Dhaka, Dhaka")
                .city("Dhaka")
                .country("Bangladesh")
                .bio("Evening food walks from Nazira Bazar to Chawkbazar: biryani, bakarkhani, lassi and kebabs.")
                .specialties(List.of("food", "history", "markets"))
                .languages(List.of("Bangla", "English"))
                .hourlyRate(BigDecimal.valueOf(800))
                .currency("BDT")
                .isAvailable(true)
                .contactMethod("chat")
                .createdAt(LocalDateTime.now().minusDays(2))
                .build(),

            LocalGuideEntry.builder()
                .user(users.get(3))
                .location("Sreemangal, Sylhet")
                .city("Sreemangal")
                .country("Bangladesh")
                .bio("Tea estate and Lawachara forest walks, with tips on where to stay and eat.")
                .specialties(List.of("nature", "tea", "birding"))
                .languages(List.of("Bangla", "English", "Sylheti"))
                .hourlyRate(BigDecimal.valueOf(600))
                .currency("BDT")
                .isAvailable(true)
                .contactMethod("chat")
                .createdAt(LocalDateTime.now().minusDays(1))
                .build(),

            LocalGuideEntry.builder()
                .user(users.get(2))
                .location("Bandarban, Chattogram")
                .city("Bandarban")
                .country("Bangladesh")
                .bio("Jeep trips to Nilgiri and Nilachal, and day hikes to waterfalls near Ruma with a local driver.")
                .specialties(List.of("hiking", "hills", "photography"))
                .languages(List.of("Bangla", "English"))
                .hourlyRate(BigDecimal.valueOf(700))
                .currency("BDT")
                .isAvailable(true)
                .contactMethod("chat")
                .createdAt(LocalDateTime.now().minusHours(10))
                .build()
        );

        localGuideRepository.saveAll(guides);
        log.info("Seeded {} local guides", guides.size());
    }

    private void seedTravelBuddies(List<UserEntry> users) {
        LocalDateTime now = LocalDateTime.now();
        List<TravelBuddyEntry> buddies = List.of(
            TravelBuddyEntry.builder()
                .requester(users.get(2))
                .destination("Sajek Valley, Rangamati")
                .destinationCountry("Bangladesh")
                .destinationCity("Sajek")
                .travelDate(now.plusDays(30))
                .returnDate(now.plusDays(32))
                .description("Overnight bus to Khagrachari, jeep to Sajek, sunrise at Konglak. Looking for two or three people to share the jeep.")
                .travelPurpose("adventure")
                .status(TravelBuddyEntry.BuddyStatus.ACTIVE)
                .interests(List.of("hills", "sunrise", "hiking"))
                .budgetRange("BDT 6,000-8,000")
                .createdAt(now.minusDays(1))
                .expiresAt(now.plusDays(29))
                .build(),

            TravelBuddyEntry.builder()
                .requester(users.get(0))
                .destination("Saint Martin's Island")
                .destinationCountry("Bangladesh")
                .destinationCity("Saint Martin")
                .travelDate(now.plusDays(45))
                .returnDate(now.plusDays(48))
                .description("Bus to Teknaf, ship to the island, one night at Chera Dwip. Happy to split a cottage.")
                .travelPurpose("leisure")
                .status(TravelBuddyEntry.BuddyStatus.ACTIVE)
                .interests(List.of("beach", "seafood", "snorkelling"))
                .budgetRange("BDT 10,000-14,000")
                .createdAt(now.minusHours(6))
                .expiresAt(now.plusDays(44))
                .build(),

            TravelBuddyEntry.builder()
                .requester(users.get(1))
                .destination("Tanguar Haor, Sunamganj")
                .destinationCountry("Bangladesh")
                .destinationCity("Sunamganj")
                .travelDate(now.plusDays(60))
                .returnDate(now.plusDays(62))
                .description("Two nights on a houseboat in monsoon season. Need four more people to fill the boat and split the cost.")
                .travelPurpose("leisure")
                .status(TravelBuddyEntry.BuddyStatus.ACTIVE)
                .interests(List.of("houseboat", "wetlands", "birding"))
                .budgetRange("BDT 8,000-11,000")
                .createdAt(now.minusHours(2))
                .expiresAt(now.plusDays(59))
                .build()
        );

        travelBuddyRepository.saveAll(buddies);
        log.info("Seeded {} travel buddies", buddies.size());
    }

    private void seedProducts(List<UserEntry> users) {
        LocalDateTime now = LocalDateTime.now();
        List<ProductEntry> products = List.of(
                product(users.get(3), "Sreemangal tea sampler", "Five estate teas from Sreemangal, 50 g each, with brewing notes.",
                        "food", 450, 40, "Sreemangal", List.of("tea", "sylhet", "gift"), now.minusDays(6)),
                product(users.get(4), "Hand-stitched nakshi kantha throw", "Cotton throw quilted by hand in Jamalpur, 150 x 200 cm.",
                        "crafts", 3200, 6, "Dhaka", List.of("handmade", "kantha", "home"), now.minusDays(4)),
                product(users.get(2), "Dry bag, 20 litres", "Roll-top waterproof bag for boat trips, haor season and jeep rides.",
                        "gear", 1200, 15, "Chattogram", List.of("waterproof", "boat", "monsoon"), now.minusDays(3)),
                product(users.get(1), "Jamdani cotton scarf", "Light handloom scarf from Rupganj weavers. Each one is slightly different.",
                        "clothing", 1800, 10, "Narayanganj", List.of("jamdani", "handloom", "scarf"), now.minusDays(2)),
                product(users.get(0), "Bangladesh rail and road map", "Folded map with train routes, ferry ghats and major highways.",
                        "books", 350, 25, "Dhaka", List.of("map", "train", "planning"), now.minusDays(1)));
        productRepository.saveAll(products);
        log.info("Seeded {} products", products.size());
    }

    private static ProductEntry product(UserEntry seller, String name, String description, String category, int price,
                                        int stock, String location, List<String> tags, LocalDateTime createdAt) {
        ProductEntry product = new ProductEntry();
        product.setId(new ObjectId());
        product.setName(name);
        product.setDescription(description);
        product.setCategory(category);
        product.setPrice(BigDecimal.valueOf(price));
        product.setStockQuantity(stock);
        product.setIsAvailable(true);
        product.setLocation(location);
        product.setTags(tags);
        product.setImages(new ArrayList<>());
        product.setSellerId(seller.getId().toHexString());
        product.setSellerUsername(seller.getUserName());
        product.setCreatedAt(createdAt);
        product.setUpdatedAt(createdAt);
        return product;
    }
}
