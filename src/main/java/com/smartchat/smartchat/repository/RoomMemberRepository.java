package com.smartchat.smartchat.repository;

import com.smartchat.smartchat.entity.Room;
import com.smartchat.smartchat.entity.RoomMember;
import com.smartchat.smartchat.entity.User;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface RoomMemberRepository extends JpaRepository<RoomMember, Long> {

    boolean existsByRoom_IdAndUser_EmailAndStatus(Long roomId, String email, RoomMember.MemberStatus status);

    boolean existsByRoom_IdAndUser_EmailAndRoleAndStatus(Long roomId, String email,
                                                          RoomMember.MemberRole role,
                                                          RoomMember.MemberStatus status);

    Optional<RoomMember> findByRoomAndUser(Room room, User user);

    Optional<RoomMember> findByRoom_IdAndUser_EmailAndStatus(Long roomId, String email, RoomMember.MemberStatus status);

    /** Id and email of each member: ids key the unread counters, emails address their WebSocket queues. */
    @Query("SELECT rm.user.id AS id, rm.user.email AS email FROM RoomMember rm "
            + "WHERE rm.room.id = :roomId AND rm.status = :status")
    List<MemberContact> findContactsByRoomIdAndStatus(@Param("roomId") Long roomId,
                                                     @Param("status") RoomMember.MemberStatus status);

    interface MemberContact {
        Long getId();

        String getEmail();
    }

    @EntityGraph(attributePaths = {"room", "room.createdBy"})
    List<RoomMember> findByUser_EmailAndStatusOrderByJoinedAtAsc(String email, RoomMember.MemberStatus status);

    @EntityGraph(attributePaths = "user")
    List<RoomMember> findByRoomAndRoleAndStatus(Room room, RoomMember.MemberRole role, RoomMember.MemberStatus status);
}
