package com.planet_ink.coffee_mud.Abilities.Common;
import com.planet_ink.coffee_mud.core.interfaces.*;
import com.planet_ink.coffee_mud.core.*;
import com.planet_ink.coffee_mud.core.collections.*;
import com.planet_ink.coffee_mud.Abilities.interfaces.*;
import com.planet_ink.coffee_mud.Areas.interfaces.*;
import com.planet_ink.coffee_mud.Behaviors.interfaces.*;
import com.planet_ink.coffee_mud.CharClasses.interfaces.*;
import com.planet_ink.coffee_mud.Commands.interfaces.*;
import com.planet_ink.coffee_mud.Common.interfaces.*;
import com.planet_ink.coffee_mud.Exits.interfaces.*;
import com.planet_ink.coffee_mud.Items.interfaces.*;
import com.planet_ink.coffee_mud.Libraries.interfaces.*;
import com.planet_ink.coffee_mud.Locales.interfaces.*;
import com.planet_ink.coffee_mud.MOBS.interfaces.*;
import com.planet_ink.coffee_mud.Races.interfaces.*;

import java.util.*;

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

/**
 * The shopkeeper's little book of names.  Each contact is a record of four
 * fields -- name, type, area and room -- escaped and piped together into a
 * single record, with the records themselves escaped and semicolon delimited
 * on the character's copy of this skill, so the book outlives the rooms and
 * the shopkeepers written in it, and is there to be read the moment the
 * character logs in.  The book itself is never shown in the character's
 * affects, since a page of names is not a condition the character is under.
 */
public class MakeTradeContacts extends CommonSkill
{
	@Override
	public String ID()
	{
		return "MakeTradeContacts";
	}

	private final static String	localizedName	= CMLib.lang().L("Make Trade Contacts");

	@Override
	public String name()
	{
		return localizedName;
	}

	@Override
	public String displayText()
	{
		return "";
	}

	@Override
	public boolean isAutoInvoked()
	{
		return true;
	}

	@Override
	public int abstractQuality()
	{
		return Ability.QUALITY_BENEFICIAL_SELF;
	}

	@Override
	public int classificationCode()
	{
		return Ability.ACODE_COMMON_SKILL | Ability.DOMAIN_INFLUENTIAL;
	}

	@Override
	public int canAffectCode()
	{
		return CAN_MOBS;
	}

	@Override
	public int canTargetCode()
	{
		return 0;
	}

	private static final String[]	triggerStrings	= I(new String[] { "TRADECONTACTING", "TRADECONTACT" });

	@Override
	public String[] triggerStrings()
	{
		return triggerStrings;
	}

	protected List<String[]> contacts = new Vector<String[]>();

	@Override
	public String miscTextFormat()
	{
		return "(([STRING(prompt=Contact name/colh=Name)..|]|[SHOPKEEPER_TYPE(prompt=Type/colh=Type)..|]"
			 +"|[AREA_NAME(prompt=Area/colh=Area)..|]|[ROOM_ID(prompt=Room ID/colh=Room)..;];))...";
	}

	@Override
	public void setMiscText(final String newMiscText)
	{
		contacts.clear();
		for(final String record : CMParms.parseSafeSemicolonList(newMiscText, true))
		{
			final List<String> fields = CMParms.parseAny(record, '|', false, true);
			if(fields.size() >= 4)
				contacts.add(new String[] { fields.get(0), fields.get(1), fields.get(2), fields.get(3) });
		}
	}

	@Override
	public void initializeClass()
	{
		if(!uninvokeEmptiesV.contains(ID()))
			uninvokeEmptiesV.add(ID());
	}
	
	@Override
	public String text()
	{
		final List<String> records = new Vector<String>();
		for(final String[] contact : contacts)
			records.add(CMParms.toSafeDelimitedListString(contact, '|'));
		return CMParms.toSafeSemicolonListString(records);
	}

	@Override
	public boolean invoke(final MOB mob, final List<String> commands, final Physical givenTarget, final boolean auto, final int asLevel)
	{
		final Ability ownedA = mob.fetchAbility(ID());
		if(!(ownedA instanceof MakeTradeContacts))
		{
			mob.tell(L("You don't keep any trade contacts."));
			return false;
		}
		final MakeTradeContacts bookA = (MakeTradeContacts)ownedA;
		final String subCmd = (commands.size() == 0)?"":commands.get(0).toUpperCase();
		if((subCmd.length() > 0)
		&&(!subCmd.equals("ADD"))
		&&(!subCmd.equals("LIST"))
		&&(!subCmd.equals("REMOVE")))
		{
			mob.tell(L("You can add, list or remove trade contacts, but not '@x1' them.", subCmd));
			return false;
		}
		if((subCmd.length() == 0)||(subCmd.equals("LIST")))
		{
			final String filter = (commands.size() > 1)?CMParms.combine(commands, 1).toUpperCase():"";
			final StringBuilder str = new StringBuilder("");
			for(int i = 0; i < bookA.contacts.size(); i++)
			{
				final String[] contact = bookA.contacts.get(i);
				if((filter.length() == 0)
				||(contact[1].toUpperCase().startsWith(filter))
				||(contact[2].toUpperCase().startsWith(filter)))
					str.append(L("@x1) @x2, @x3, of @x4\n\r", "" + (i + 1), contact[0], contact[1], contact[2]));
			}
			if(str.length() == 0)
				mob.tell((filter.length() > 0)?L("You have no trade contacts of that type or area."):L("You have not made any trade contacts yet."));
			else
				mob.tell(L("Your trade contacts:\n\r@x1", str.toString()));
			return true;
		}
		int removeNum = 0;
		if(subCmd.equals("ADD"))
		{
			if(commands.size() < 2)
			{
				mob.tell(L("Add which trade contact?"));
				return false;
			}
			final Room R = mob.location();
			final Environmental E = CMLib.english().fetchEnvironmental(R.inhabitants(), CMParms.combine(commands, 1), false);
			if(!(E instanceof MOB))
			{
				mob.tell(L("There is no shopkeeper here by that name."));
				return false;
			}
			final MOB contactM = (MOB)E;
			final String contactName = CMStrings.removeColors(contactM.Name());
			if((contactM == mob)||(contactName.equalsIgnoreCase(CMStrings.removeColors(mob.Name()))))
			{
				mob.tell(L("You can't count yourself among your trade contacts."));
				return false;
			}
			final ShopKeeper SK = CMLib.coffeeShops().getShopKeeper(contactM);
			if((SK == null)
			&&(!(contactM instanceof Banker))
			&&(!(contactM instanceof PostOffice)))
			{
				mob.tell(L("@x1 is no shopkeeper.", contactM.name()));
				return false;
			}
			final String roomID = CMLib.map().getExtendedRoomID(R);
			if(bookA.contacts.size() >= (5 + mob.phyStats().level() + (10 * getXLEVELLevel(mob))))
			{
				mob.tell(L("You can't keep track of any more trade contacts."));
				return false;
			}
			for(final String[] contact : bookA.contacts)
			{
				if((contact[0].equalsIgnoreCase(contactName))
				&&(contact[3].equalsIgnoreCase(roomID)))
				{
					mob.tell(L("You already count @x1 among your trade contacts.", contactName));
					return false;
				}
			}
			String typeStr = "";
			final CoffeeShop shop = (SK == null) ? null : SK.getShop(contactM);
			if(shop != null)
			{
				if(shop.isSold(ShopKeeper.DEAL_ANYTHING))
					typeStr = "*Anything*";
				else
				for(int d = 1; d < ShopKeeper.DEAL_DESCS.length; d++)
				{
					if(shop.isSold(d))
					{
						typeStr = CMLib.coffeeShops().localizedStoreItemTerm(d);
						break;
					}
				}
			}
			if(typeStr.length() == 0)
			{
				if(contactM instanceof Banker)
					typeStr = CMLib.coffeeShops().localizedStoreItemTerm(ShopKeeper.DEAL_BANKER);
				else
				if(contactM instanceof PostOffice)
					typeStr = CMLib.coffeeShops().localizedStoreItemTerm(ShopKeeper.DEAL_POSTMAN);
				else
					typeStr = "Shopkeeper";
			}
			final Area areaA = CMLib.map().areaLocation(contactM);
			final String areaStr = (areaA == null)?"":CMStrings.removeColors(areaA.Name());
			if(!super.invoke(mob, commands, givenTarget, auto, asLevel))
				return false;
			final CMMsg msg = CMClass.getMsg(mob, null, this, CMMsg.MSG_HANDS, CMMsg.MSG_HANDS, CMMsg.MSG_HANDS, auto?"":L("<S-NAME> write(s) @x1 down in <S-HIS-HER> trade contacts.", contactName));
			if(mob.location().okMessage(mob, msg))
			{
				mob.location().send(mob, msg);
				bookA.contacts.add(new String[] { contactName, typeStr, areaStr, roomID });
			}
			return true;
		}
		if(commands.size() < 2)
		{
			mob.tell(L("Remove which trade contact?"));
			return false;
		}
		final String arg = CMParms.combine(commands, 1);
		if(CMath.isInteger(arg))
			removeNum = CMath.s_int(arg);
		else
		for(int i = 0; i < bookA.contacts.size(); i++)
		{
			if(bookA.contacts.get(i)[0].equalsIgnoreCase(arg))
				removeNum = i + 1;
		}
		if((removeNum < 1)||(removeNum > bookA.contacts.size()))
		{
			mob.tell(L("There is no trade contact by that number or name."));
			return false;
		}
		if(!super.invoke(mob, commands, givenTarget, auto, asLevel))
			return false;
		final String goneName = bookA.contacts.get(removeNum - 1)[0];
		final CMMsg msg = CMClass.getMsg(mob, null, this, CMMsg.MSG_HANDS, CMMsg.MSG_HANDS, CMMsg.MSG_HANDS, auto?"":L("<S-NAME> scratch(es) @x1 out of <S-HIS-HER> trade contacts.", goneName));
		if(mob.location().okMessage(mob, msg))
		{
			mob.location().send(mob, msg);
			bookA.contacts.remove(removeNum - 1);
		}
		return true;
	}

	@Override
	public boolean tick(final Tickable ticking, final int tickID)
	{
		if(super.amDestroyed||super.unInvoked)
			return false;
		return true;
	}

}
