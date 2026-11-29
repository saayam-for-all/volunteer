package org.sfa.volunteer.model;

import com.fasterxml.jackson.annotation.JsonBackReference;
import jakarta.persistence.*;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.ColumnTransformer;

import java.awt.*;
import java.time.ZonedDateTime;
import java.time.LocalDate;
import java.util.Objects;

@Entity
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "users", uniqueConstraints = {
        @UniqueConstraint(name = "uk_users_primary_email_address", columnNames = "primary_email_address"),
        @UniqueConstraint(name = "uk_users_primary_phone_number", columnNames = "primary_phone_number")
})
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "user_id", nullable = false)
    private String id;

    @Column(name = "first_name")
    private String firstName;

    @Column(name = "middle_name")
    private String middleName;

    @Column(name = "last_name")
    private String lastName;

    @NotBlank(message = "Full name cannot be blank.")
    @Column(name = "full_name")
    private String fullName;

    @Email
//    @NotBlank(message = "Email address cannot be null.")
    @Column(name = "primary_email_address")
    private String primaryEmailAddress;

    //    @NotBlank(message = "Phone number cannot be blank")
    @Column(name = "primary_phone_number")
    private String primaryPhoneNumber;

    @Column(name = "time_zone")
    private String timeZone;

    @Column(name = "dob")
    private LocalDate dob;

    @Column(name = "is_eu", nullable = false)
    private Boolean isEu;

    @Column(name = "external_auth_provider")
    private String externalAuthProvider;

    @Column(name = "profile_picture_path")
    private String profilePicturePath;

    @Column(name = "addr_ln1")
    private String addressLine1;

    @Column(name = "addr_ln2")
    private String addressLine2;

    @Column(name = "addr_ln3")
    private String addressLine3;

    @Column(name = "city_name")
    private String city;

    @Column(name = "zip_code")
    private String zipCode;

    @Column(name = "gender")
    private String gender;

    @Column(name = "last_location", columnDefinition = "point")
    @ColumnTransformer(write = "?::point")
    private Point lastLocation;

    @Column(name = "language_1")
    private Long language1;

    @Column(name = "language_2")
    private Long language2;

    @Column(name = "language_3")
    private Long language3;

    @Column(name = "promotion_wizard_stage")
    private Integer volunteerStage;

    @Column(name = "promotion_wizard_last_updated_at")
    private ZonedDateTime volunteerUpdateDate;

    @Column(name = "last_updated_at")
    private ZonedDateTime lastUpdateDate;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "state_id")
    @JsonBackReference
    private State state;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "country_id")
    @JsonBackReference
    private Country country;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_status_id", nullable = false)
    @JsonBackReference
    private UserStatus userStatus;

//    @ManyToOne(fetch = FetchType.LAZY)
//    @JoinColumn(name = "user_category_id", nullable = false)
//    @JsonBackReference
//    private UserCategory userCategory;

    @OneToOne(mappedBy = "user", fetch = FetchType.LAZY, cascade = CascadeType.ALL)
    private UserAdditionalDetail additionalDetail;

    //@OneToOne(mappedBy = "user", fetch = FetchType.LAZY) //, cascade = CascadeType.ALL
    @Transient
    private Volunteer volunteer;

    @Override
    public String toString() {
        return "User{" +
                "id=" + id +
                ", firstName='" + firstName + '\'' +
                ", middleName='" + middleName + '\'' +
                ", lastName='" + lastName + '\'' +
                ", fullName='" + fullName + '\'' +
                ", emailAddress='" + primaryEmailAddress + '\'' +
                ", phoneNumber='" + primaryPhoneNumber + '\'' +
                ", timeZone='" + timeZone + '\'' +
                ", profilePicturePath='" + profilePicturePath + '\'' +
                ", addressLine1='" + addressLine1 + '\'' +
                ", addressLine2='" + addressLine2 + '\'' +
                ", addressLine3='" + addressLine3 + '\'' +
                ", city='" + city + '\'' +
                ", zipCode='" + zipCode + '\'' +
                ", lastUpdateDate=" + lastUpdateDate +
                ", state=" + state +
                ", country=" + country +
                ", userStatus=" + userStatus +
               // ", userCategory=" + userCategory +
                ", volunteerStage=" + volunteerStage +
                ", volunteerUpdateDate=" + volunteerUpdateDate +
                '}';
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        User user = (User) o;
        return Objects.equals(id, user.id) &&
                Objects.equals(firstName, user.firstName) &&
                Objects.equals(middleName, user.middleName) &&
                Objects.equals(lastName, user.lastName) &&
                Objects.equals(fullName, user.fullName) &&
                Objects.equals(volunteerUpdateDate, user.volunteerUpdateDate) &&
                Objects.equals(volunteerStage, user.volunteerStage) &&
                Objects.equals(primaryEmailAddress, user.primaryEmailAddress) &&
                Objects.equals(profilePicturePath, user.profilePicturePath) &&
                Objects.equals(primaryPhoneNumber, user.primaryPhoneNumber);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, firstName, middleName, lastName, fullName, primaryEmailAddress, profilePicturePath, primaryPhoneNumber, volunteerStage, volunteerUpdateDate);
    }
}
