/*
 * Copyright (C) 2026 Servoy BV
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.sablo.specification;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * SVY-21571 - servoycore-errorbean carries "deprecated": "true" (to stay hidden from the
 * component palette/placement, per SVY-19023) but is also the designated
 * FormElement.ERROR_BEAN runtime fallback substituted for any missing component spec, so it
 * must not be treated as "just another deprecated spec" by consumers that key off
 * isDeprecated() to skip/flag something. The "alwaysGenerateTemplate" tag lets a spec opt out
 * of that skip/flag behaviour while keeping isDeprecated() == true everywhere else (palette,
 * drag-create, outline, etc. are all unaffected).
 *
 * This pins what both ComponentTemplateGenerator (skip deprecated specs from code generation) and
 * ServoyBuilder.checkSpecs (raise a DeprecatedSpecification marker for a deprecated spec placed on a form)
 * read from the spec: {@code isDeprecated()} and {@code hasTag("alwaysGenerateTemplate")}.
 */
class WebObjectSpecificationAlwaysGenerateTemplateTagTest
{
	private static WebObjectSpecification parse(String json) throws Exception
	{
		return WebObjectSpecification.parseSpec(json, "servoycore", null, null);
	}

	@Test
	void errorbeanIsDeprecatedButTaggedAlwaysGenerateTemplate() throws Exception
	{
		WebObjectSpecification errorbean = parse(
			"{\"name\":\"servoycore-errorbean\",\"deprecated\":\"true\",\"tags\":{\"alwaysGenerateTemplate\":true},\"model\":{}}");

		assertTrue(errorbean.isDeprecated(), "errorbean must stay deprecated (hidden from the palette, SVY-19023)");
		assertTrue(errorbean.hasTag("alwaysGenerateTemplate"), "errorbean must carry the alwaysGenerateTemplate tag");
	}

	@Test
	void ordinaryDeprecatedSpecWithoutTheTagIsStillTreatedAsDeprecated() throws Exception
	{
		WebObjectSpecification defaultLoadingIndicator = parse(
			"{\"name\":\"servoycore-defaultLoadingIndicator\",\"deprecated\":\"true\",\"model\":{}}");

		assertTrue(defaultLoadingIndicator.isDeprecated());
		assertFalse(defaultLoadingIndicator.hasTag("alwaysGenerateTemplate"));
	}

	@Test
	void tagAloneWithoutDeprecatedHasNoEffectOnTheSkipCondition() throws Exception
	{
		// a spec could carry the tag without being deprecated at all (e.g. future-proofing)
		WebObjectSpecification spec = parse("{\"name\":\"testpkg-button\",\"tags\":{\"alwaysGenerateTemplate\":true},\"model\":{}}");

		assertFalse(spec.isDeprecated());
		assertTrue(spec.hasTag("alwaysGenerateTemplate"));
	}
}
