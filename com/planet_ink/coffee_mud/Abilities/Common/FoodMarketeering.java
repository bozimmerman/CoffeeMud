/*
	Copyright 2026-2026 Bo Zimmerman

	Licensed under the Apache License, Version 2.0 (the "License");
	you may not use this file except in compliance with the License.
	You may obtain a copy of the License at

		http://www.apache.org/licenses/LICENSE-2.0

	Unless required by applicable law or agreed to in writing, software
	distributed under the License is distributed on an "AS IS" BASIS,
	WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
	See the License for the specific language governing permissions and
	limitations under the License.
*/
package com.planet_ink.coffee_mud.Abilities.Common;

import java.util.List;

import com.planet_ink.coffee_mud.core.interfaces.*;
import com.planet_ink.coffee_mud.core.*;
import com.planet_ink.coffee_mud.Items.interfaces.*;
import com.planet_ink.coffee_mud.MOBS.interfaces.*;

/**
 * A marketeer of food and drink.  It is the ordinary player shop, except that
 * only food and drink may be put up for sale in it.
 */
public class FoodMarketeering extends Merchant
{
	@Override
	public String ID()
	{
		return "FoodMarketeering";
	}

	private final static String	localizedName	= CMLib.lang().L("Food Marketeering");

	@Override
	public String name()
	{
		return localizedName;
	}

	private static final String[]	triggerStrings	= I(new String[] { "FOODMARKETEERING", "FOODMARKET" });

	@Override
	public String[] triggerStrings()
	{
		return triggerStrings;
	}

	public FoodMarketeering()
	{
		super();
		whatIsSoldMask = ShopKeeper.DEAL_FOODSELLER;
	}

	@Override
	public boolean doISellThis(final Environmental thisThang)
	{
		return ((thisThang instanceof Food)||(thisThang instanceof Drink));
	}

	@Override
	protected boolean canSell(final MOB mob, final Environmental E)
	{
		if((!(E instanceof Food))&&(!(E instanceof Drink)))
		{
			commonTelL(mob,"@x1 is not food or drink.",E.name());
			return false;
		}
		return super.canSell(mob, E);
	}

	@Override
	public boolean invoke(final MOB mob, final List<String> commands, final Physical givenTarget, final boolean auto, final int asLevel)
	{
		makeActive(mob);
		if(commands.size()==0)
		{
			commonTelL(mob,"Food market what? Enter \"foodmarket list\" for a list or \"foodmarket item value\" to sell something.");
			return false;
		}
		return super.invoke(mob,commands,givenTarget,auto,asLevel);
	}
}
