package uback.rodvieirasilva.github.io.transfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uback.rodvieirasilva.github.io.settings.DestinationSettings

class DestinationTypeTest {

    @Test
    fun `ids are unique and resolvable`() {
        assertEquals(destinationTypes.size, destinationTypes.map { it.id }.toSet().size)
        destinationTypes.forEach { type ->
            assertEquals(type, destinationType(type.id))
        }
        assertEquals(SmbNasDestination, destinationType("unknown"))
    }

    @Test
    fun `smb destination maps to an smb config and no s3 config`() {
        val dest = DestinationSettings(
            type = "smb_nas",
            host = "nas",
            port = 445,
            share = "backup",
            basePath = "phones",
            username = "user",
            password = "pw",
            domain = "workgroup",
        )
        val type = destinationType(dest.type)
        assertEquals(
            SmbConnectionConfig("nas", 445, "backup", "phones", "user", "pw", "workgroup"),
            type.smbConfig(dest),
        )
        assertNull(type.s3Config(dest))
        assertTrue(type.showsPort)
        assertTrue(type.showsParallel)
        assertEquals("Host / IP", type.hostLabel)
    }

    @Test
    fun `s3 destination maps to an s3 config with its own labels`() {
        val dest = DestinationSettings(
            type = "s3",
            host = "https://s3.example.com",
            share = "bucket",
            basePath = "prefix",
            username = "key",
            password = "secret",
            domain = "",
        )
        val type = destinationType(dest.type)
        val s3 = type.s3Config(dest)
        assertNotNull(s3)
        assertEquals("https://s3.example.com", s3!!.endpoint)
        assertEquals("us-east-1", s3.region)
        assertEquals("bucket", s3.bucket)
        assertEquals("prefix", s3.prefix)
        assertEquals("key", s3.accessKey)
        assertEquals("secret", s3.secretKey)
        assertEquals(false, type.showsPort)
        assertEquals(false, type.showsParallel)
        assertEquals("Endpoint (https://...)", type.hostLabel)
        assertEquals("Bucket", type.shareLabel)
        assertEquals("Secret key", type.secretLabel)
    }

    @Test
    fun `s3 region is kept when configured`() {
        val dest = DestinationSettings(type = "s3", host = "h", share = "b", domain = "eu-west-1")
        assertEquals("eu-west-1", destinationType("s3").s3Config(dest)!!.region)
    }
}
