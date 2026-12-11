package com.loopharbor.music

import com.loopharbor.music.account.AuthValidator
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AuthValidatorTest {

    @Test
    fun validSignUpFieldsReturnNullErrors() {
        assertNull(AuthValidator.validateDisplayName("Alex"))
        assertNull(AuthValidator.validateEmail("alex@example.com"))
        assertNull(AuthValidator.validatePassword("secret123"))
        assertNull(AuthValidator.validateConfirmPassword("secret123", "secret123"))
    }

    @Test
    fun invalidSignUpFieldsReturnClearMessages() {
        assertNotNull(AuthValidator.validateDisplayName(" "))
        assertNotNull(AuthValidator.validateDisplayName("A"))
        assertNotNull(AuthValidator.validateEmail("not-an-email"))
        assertNotNull(AuthValidator.validatePassword("12345"))
        assertNotNull(AuthValidator.validateConfirmPassword("secret123", "different"))
    }
}
