package org.adnan.travner.service;

import org.adnan.travner.entry.ItineraryEntry;
import org.adnan.travner.entry.UserEntry;
import org.adnan.travner.repository.ItineraryRepository;
import org.adnan.travner.repository.UserRepository;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Private itineraries must stay invisible to everyone except their author. */
@ExtendWith(MockitoExtension.class)
class ItineraryServiceTest {

    @Mock private ItineraryRepository itineraryRepository;
    @Mock private UserRepository userRepository;
    @InjectMocks private ItineraryService itineraryService;

    private final UserEntry rafi = UserEntry.builder().id(new ObjectId()).userName("rafi").build();
    private final ObjectId privateId = new ObjectId();

    private ItineraryEntry privateItinerary() {
        return ItineraryEntry.builder().id(privateId).title("Secret Sajek trip").author(rafi).isPublic(false).build();
    }

    @Test
    void privateItineraryIsHiddenFromOthersAndVisibleToItsAuthor() {
        when(itineraryRepository.findById(privateId)).thenReturn(Optional.of(privateItinerary()));

        assertThat(itineraryService.getItineraryById(privateId.toHexString(), null)).isEmpty();
        assertThat(itineraryService.getItineraryById(privateId.toHexString(), "someone_else")).isEmpty();
        assertThat(itineraryService.getItineraryById(privateId.toHexString(), "rafi")).isPresent();
    }

    @Test
    void othersSeeOnlyPublicItinerariesOnAUsersList() {
        when(userRepository.findByuserName("rafi")).thenReturn(rafi);
        when(itineraryRepository.findByAuthor_IdAndIsPublicTrue(any(), any())).thenReturn(Page.empty());

        itineraryService.getItinerariesByUser("rafi", "visitor", PageRequest.of(0, 10));

        verify(itineraryRepository, never()).findByAuthor_Id(any(), any());
    }

    @Test
    void authorSeesTheirPrivateItinerariesOnTheirOwnList() {
        when(userRepository.findByuserName("rafi")).thenReturn(rafi);
        when(itineraryRepository.findByAuthor_Id(any(), any()))
                .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(privateItinerary())));

        assertThat(itineraryService.getItinerariesByUser("rafi", "rafi", PageRequest.of(0, 10)).getContent())
                .hasSize(1);
    }
}
