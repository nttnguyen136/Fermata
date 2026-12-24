package me.aap.fermata.media.engine;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class BitmapCacheTest {
	@Test
	public void thumbnailDecodeKeepsEnoughPixelsForTheLongerEdge() {
		assertEquals(8, BitmapCache.sampleSize(4096, 2048, 432));
		assertEquals(8, BitmapCache.sampleSize(2048, 4096, 432));
		assertEquals(2, BitmapCache.sampleSize(864, 864, 432));
		assertEquals(1, BitmapCache.sampleSize(863, 863, 432));
		assertEquals(1, BitmapCache.sampleSize(96, 64, 432));
		assertEquals(1, BitmapCache.sampleSize(-1, -1, 432));
		assertEquals(1, BitmapCache.sampleSize(4096, 4096, 0));
	}
}
